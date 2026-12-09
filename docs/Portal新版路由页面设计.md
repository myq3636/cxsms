# Portal 新版路由页面设计

> 日期：2026-12-01。状态：**已实现第一期**（第 12 节），还没在有 Portal 数据库的环境里联调。第 11 节的问题都已确认；号码路由单独页面见 5.4（网关侧见《号码路由单独文件设计》，已实现），`showRoutingCompare` 的新格式见 9.1。
>
> 依据：
> - Portal 现有页面：`portal/app/html/routing.html`、`app/scripts/routing.js`、`update-routing.js`，以及 `op-routing.js`、`num-routing.js`；
> - Portal 后端：`AdminController` 的 `/routing/*`、`/oprouting/*`，`RoutingInfoServiceImpl`、`OPRoutingInfoServiceImpl`、`ThirdPartyLoginHelper.reloadRoute`；
> - 网关：《路由配置说明》《路由重构设计》《路由增量reload与通道路由索引设计》，`com.king.gmms.routing.rule.RuleSet` / `RuleIndex`，`A2PCustomerManager.loadRoutingInfoToRedis` / `buildChannelIndex`；
> - 测试服务器 A 上的 `conf/routing/` 和 Redis 内容（2026-12-01 查看）。

## 1. 结论：旧页面在新版本上读不到、写了也不生效

| 环节 | 旧页面怎么做 | 新版本的情况 | 结果 |
|---|---|---|---|
| 查询 | 读 Redis `routingInfoCoreEngine1.RoutingRelayInfo_{ossid}`、`SenderRoutingRelayInfo_*`、`ContentKeywordRoutingRelayInfo_*`、`Backup*RoutingRelayInfo{1..19}_*`、`Sec*` 等 Hash，拼出 `type` 1～24 | 新 Core 只写 `routingInfo{Core}.Rules:{文件名}`（《路由配置说明》7.1），旧 key 不再写 | **查不到路由** |
| 保存 | 写 DB `routing_info`，再生成 `{客户}_routingInfo.cfg`，配置名是 `A2PSenderRoutingRelay`、`A2PContentKeywordRoutingRelay`、`A2PRoutingRelay` | 旧配置名**不生效**，加载时 `WARN [ROUTING] ... not used` | **改了不生效**，客户的规则全部失效后走默认路由或路由失败 |
| 运营商 / 号码路由 | `op-routing`、`num-routing` 另写一个 `{客户}_OP_routingInfo.cfg`，同样写 `CCBSSID`，配置名 `A2POPRoutingRelay`、`A2PNumberRoutingRelay` | 两个文件 `CCBSSID` 相同时**只用一个**（`RuleIndex`：`routing files {} and {} have the same CCBSSID`）；配置名也是旧的 | 两个文件互相覆盖，其中一个整体不生效 |
| 规则模型 | 类型 = 发送方 / 关键字 / 国家码 × 主 + 备份 1～7（`type` 1～24），每行一个通道和比例 | 4 层（二次、号码、运营商、普通）× 主 + 备份 1～10；每条规则有 `Priority`，条件可组合（发送方 + 关键字 + 排除条件），一条规则多个前缀 | 旧表结构表达不了新规则 |
| reload | telnet 7000 发 `routingInfo -a` | 仍可用（smsui 翻译成 `RELOAD_ROUTING:-a` 发到 `channel:gmms:control`），增量加载 | 可沿用 |

所以新页面不是在旧页面上加字段，而是**按新的规则模型重做读、写、发布三部分**；旧的路由、运营商路由、号码路由三个页面在新页面上线后下线（第 9 节）。

## 2. 旧页面的逻辑（保留哪些）

- **选客户、选国家查询**：客户来自 `/customer/list`（同时带回通道列表 `dc`），国家来自 `/country/list`。→ 保留。
- **单价**：`/unit/showprice?ssid=0` 取全部单价，按 `ssid + country_code` 找客户单价和通道单价；国家码 1（美国、加拿大）分别显示。→ 保留，扩展到权重通道的每个通道。
- **成本高于报价时钉钉告警**：保存时通道单价 > 客户单价，发 `customer--->country--->vendor, price:cost--->a:b`。→ 保留，改成发布时检查。
- **一个国家多个国家码**：旧代码按国家把每个国家码各写一条记录。→ 新规则一条规则可以写多个前缀（`PhonePrefix=7;77`），选国家时把它的所有国家码填进前缀。
- **全局锁**：`routingFlagCache` 防止两个人同时生成文件。→ 保留，加上文件版本检查（6.4）。
- **同步价格**（`/routing/syncUnitPrice`）：和路由无关，保留按钮。
- 不保留：`localStorage` 传整行数据给编辑弹窗（改成按 id 取）；删除后 `sleep(2000)` 忙等（改成发布后轮询生效状态）。

## 3. 新版本路由要表达的东西

一个客户 **一个文件** `conf/routing/{客户名}_routingInfo.cfg`（`CCBSSID: {ssid}`），默认路由是 `{业务类型}_default_routingInfo.cfg`（不写 `CCBSSID`）。文件里的一条规则：

| 维度 | 取值 |
|---|---|
| 层 | 二次 `Sec`、号码 `Number`、运营商 `OP`、普通 `Main` |
| 级 | 0 主路由；1～10 备份（号码层只有 0） |
| 分组 | 普通、二次：`PhonePrefix`（`;` 分隔，`all`）；号码：`Number`；运营商：`Opid`（具体运营商、`国家码*10000`、`-2`） |
| `Priority` | 1～100，同一层、同一级、同一分组里不能重复 |
| `Relay` | 单个 `V1`；权重 `V1:70,V2:30`；轮流 `V1,V2` |
| 条件 | `Sender`、`KeywordId`、`ExcludeSender`、`ExcludeKeywordId`、`ExcludePhonePrefix`（必须在 `PhonePrefix` 之下） |
| 内容模板 | `ReplaceContentByTemplate`、`IsReplaceTemplateBySender` |

选路顺序：层（二次 → 号码 → 运营商 → 普通 → 默认文件）→ 分组（由具体到宽泛）→ 组内 `Priority` 从小到大，命中即定。页面的排序和展示都按这个顺序，用户看到的顺序就是匹配顺序。

## 4. 数据来源和存储

### 4.1 三份数据

| 数据 | 在哪 | 页面怎么用 |
|---|---|---|
| **编辑中的规则** | Portal DB 新表 `routing_rule`（4.2） | 页面增删改的对象；发布时由它生成整个文件 |
| **网关实际在用的规则** | Redis（state）`routingInfo{Core}.Rules:{文件名}`；每个 Core 一份，`SMEMBERS routingkey` 列出全部 | 显示每条规则“是否生效”、`Relay` 解析出的 ssid（`-1` = 通道不在 cm.cfg）、`_warnings` |
| **加载结果** | `config:files:{Core}:{NodeID}` 的 `routing.version`、`routing.loadedAt`、`routing.result`、`routing.failed` | 发布后确认每个 Core 已加载、这个文件有没有失败 |
| （辅助）文件文本 | `config:file:routing:{版本}`，field = 文件名，值 = `{"配置名":"规则…"}` | 导入（第 8 节）、检查服务器上的文件有没有被手工改过（6.4） |
| （辅助）通道索引 | `config:file:routing:{版本}:channel`、`:channelRoutes` | “通道反查”页签（5.5） |

不再自己解析 Redis 拼路由，“在用的规则”以 `Rules` 为准（它是从内存里的规则直接生成的，《路由配置说明》7.1）。

### 4.2 新表

```sql
CREATE TABLE routing_rule (
  id            INT AUTO_INCREMENT PRIMARY KEY,
  file_name     VARCHAR(64)  NOT NULL,   -- 文件名去掉 _routingInfo.cfg：客户名、OTP_default，或号码文件 {客户}_num
  ossid         INT          NOT NULL,   -- 客户 ssid；默认路由文件为 0
  layer         VARCHAR(8)   NOT NULL,   -- sec / number / op / main
  level         TINYINT      NOT NULL,   -- 0 主路由，1～10 备份
  groups        TEXT,                    -- 前缀 / 运营商 id，; 分隔；号码层为空，号码在 routing_rule_number
  priority      TINYINT      NOT NULL,   -- 1～100
  relay         VARCHAR(512) NOT NULL,   -- 通道名：V1 | V1:70,V2:30 | V1,V2
  sender        VARCHAR(1024),
  keyword_id    VARCHAR(512),
  exclude_sender        VARCHAR(1024),
  exclude_keyword_id    VARCHAR(512),
  exclude_phone_prefix  VARCHAR(1024),
  template_id   VARCHAR(64),
  template_by_sender    TINYINT DEFAULT 0,
  remark        VARCHAR(256),            -- 备注，生成文件时写成规则上一行的 # 注释
  status        TINYINT      NOT NULL,   -- 0 已发布；1 修改待发布；2 新增待发布；3 删除待发布
  published     TEXT,                    -- status=1 时，修改前（已发布）的内容 JSON，用于差异和撤销
  updated_by    VARCHAR(64), updated_at DATETIME,
  KEY idx_file (file_name), KEY idx_ossid (ossid)
);

CREATE TABLE routing_publish (
  id            INT AUTO_INCREMENT PRIMARY KEY,
  file_name     VARCHAR(64) NOT NULL,
  ossid         INT NOT NULL,
  file_text     MEDIUMTEXT NOT NULL,     -- 这次发布的完整文件
  file_md5      CHAR(32) NOT NULL,
  base_md5      CHAR(32),                -- 发布前服务器上的文件（6.4）
  result        VARCHAR(16),             -- ok / partial / failed / timeout
  detail        TEXT,                    -- 每个 Core 的加载结果、失败原因
  published_by  VARCHAR(64), published_at DATETIME,
  KEY idx_file (file_name, published_at)
);

-- 号码层规则的号码，一个号码一行（5.4）
CREATE TABLE routing_rule_number (
  rule_id       INT NOT NULL,
  number        VARCHAR(32) NOT NULL,    -- 去掉 + 的纯数字
  file_name     VARCHAR(64) NOT NULL,    -- 冗余，用于按文件查重和按号码搜索
  PRIMARY KEY (rule_id, number),
  KEY idx_number (number),
  KEY idx_file_number (file_name, number)
);
```

- 一条 DB 记录 = 文件里一个 `( )`。一条规则写多个前缀时 `groups` 存多个，不像旧表那样按国家码拆成多行。
- 旧表 `routing_info`、`op_routing_info` 不删，新页面不再读写（第 9 节）。

## 5. 页面

入口：菜单“路由管理”换成新页面 `routing-v2.html`（`app/scripts/routing-v2.js`），沿用 layui + X-admin 的写法。页面分 3 个页签。

### 5.1 页签一：规则

```text
┌ 路由管理 ───────────────────────────────────────────────────────────────────────────────┐
│ 文件 [CUST8801 (8801) ▼]   国家 [中国 ▼]  层 [全部 ▼]  级 [全部 ▼]  通道 [▼]  发送方 [    ] │
│ [查询] [新增规则] [从服务器导入] [预览并发布 (3 条待发布)] [同步价格]                       │
│ 状态：已发布 2026-12-01 10:20 by admin · CoreEngine1/2/3 均已加载 ✓ · 业务类型 OTP，默认文件 OTP_default │
├──┬────────┬──────┬─────────┬────┬──────────────────┬───────────────────┬──────┬──────┬────┬──────┬──────┤
│# │层 / 级  │国家  │分组     │优先│条件              │通道（ssid）  权重  │客户价 │通道价│模板│状态  │操作  │
├──┼────────┼──────┼─────────┼────┼──────────────────┼───────────────────┼──────┼──────┼────┼──────┼──────┤
│2 │运营商 主│中国移动│860001  │10 │发送方 BANK        │V3(83)             │0.030 │0.025│    │生效  │      │
│3 │普通 主  │中国  │86138    │10 │排除 BANK;PAY      │C(90)              │0.030 │0.008│    │待发布│      │
│4 │普通 主  │中国  │86       │50 │                  │V1(81) 70 / V2(82) 30│0.030│0.020/0.035│ │生效 │      │
│5 │普通 备1 │全部  │all      │10 │                  │V9(89)             │  —   │  —  │    │通道不在cm│   │
└──┴────────┴──────┴─────────┴────┴──────────────────┴───────────────────┴──────┴──────┴────┴──────┴──────┘
  _warnings：A2PRoutingRelay: the old routing config name is not used any more ...
```

- **文件下拉**：所有客户（`/customer/list`），再加“默认路由：{业务类型}”（来自 `routingkey` 里的 `*_default` 和 `routing_rule` 里的默认文件）。选客户时显示它的业务类型和会用到的默认文件（客户的 `CustomerServiceType`，从 `config:file:cm:{版本}` 里这个客户的块取）。
- **排序 = 匹配顺序**：层（二次、号码、运营商、普通）→ 级（主、备 1…10）→ 分组（同层同级里按前缀长到短、`all` 最后；运营商具体 → 国家级 → `-2`）→ `Priority`。同一分组的行加底色分组，让用户看清“优先级只在组内比较”。
- **一条规则多个分组**：表里一行，“分组”列显示前 3 个，多的折叠（`86;86135;… 共 6 个`），悬停显示全部。按国家筛选时，分组里有任何一个前缀属于这个国家就显示。
- **国家列**：前缀按 `country_info.country_code` 最长匹配得到国家；运营商 id 用 `opid / 10000` 得到国家码，再显示运营商名（`countries[].opList`）；`all`、`-2` 显示“全部”。
- **单价**：每个通道一个价格；通道价 > 客户价标红。国家码 1 沿用旧页面的“查看单价”弹窗（美、加分开）。`all` 和跨多个国家的规则不显示单价。
- **状态列**（发布后的规则和 Redis `Rules` 比较，4.1）：

  | 状态 | 条件 |
  |---|---|
  | 生效 | 每个 Core 的 `Rules:{文件}` 里都有 `{层}:{级}:{分组}:{优先级}`，且 `Relay` 的 ssid 和页面的通道一致 |
  | 待发布 / 待删除 | `status` 1、2 / 3 |
  | 通道不在 cm.cfg | `Rules` 里 `Relay` 是 `-1`（命中这条规则的 MT 会去找备份） |
  | 未生效 | 已发布但 `Rules` 里没有：文件加载失败（看 `routing.failed`）或 Core 还没 reload |
  | Core 不一致 | 各 Core 的结果不同（例如某个 Core 没收到 reload），显示哪个 Core |

- **操作**：编辑、复制为新规则（常用于“同样的规则再加一级备份”）、删除（标记 `status=3`，发布后才真正删除）、撤销未发布的修改。

- **行数多时**：规则表用 layui 分页（每页 50 条），按层折叠（每层一个标题行，显示条数，点击展开）；筛选条件在后端执行。

### 5.2 编辑弹窗

```text
┌ 新增 / 修改规则 ─────────────────────────────────────────────┐
│ 层   (•) 普通  ( ) 运营商  ( ) 二次     （号码路由在单独页面，5.4）│
│ 级   [主路由 ▼]                                               │
│ 前缀 [国家 中国 ▼ → 86] [+号段 86138] [all]   已选：86;86138   │   运营商层：[国家▼][运营商▼]/国家级/所有
│ 优先级 [10]  （本组已用：50；1～100，小的先匹配）             │
│ 通道 方式 (•) 单个 ( ) 按权重 ( ) 轮流                         │
│      [V1 ▼] [70] [删]   [V2 ▼] [30] [删]   [+ 通道]            │
│      客户价 0.030 · V1 0.020 · V2 0.035 ⚠ 高于客户价           │
│ 发送方 [BANK;PAY]          排除发送方 [      ]                 │
│ 关键字 [   ]               排除关键字 [      ]                 │
│ 排除号段 [86170;86171]     （必须在所选前缀之下）              │
│ 内容模板 [tpl_A ▼]  [ ] 只对上面的发送方替换                   │
│ 备注 [         ]                                              │
│                                         [保存为待发布] [取消]  │
└──────────────────────────────────────────────────────────────┘
```

- 通道下拉用 `/customer/list` 的 `dc`（显示 `名称 (ssid)`），写进文件的是名称（cm.cfg 的块名）。
- 关键字下拉、模板下拉读 `contentTemplate.cfg` 在 Redis 里的内容（`config:file:contentTemplate:{版本}`，实现时确认名称）；读不到时允许手填。
- 保存时做第 7 节的检查，不通过不能保存；同组优先级冲突时提示“本组已用的优先级”。

### 5.3 预览并发布

```text
┌ 发布 CUST8801_routingInfo.cfg ─────────────────────────────────┐
│ 变更：新增 1 · 修改 1 · 删除 1                                    │
│ ⚠ 成本高于报价：CUST8801 ---> 中国 ---> V2, price:cost ---> 0.030:0.035 │
│ ┌ 差异（左：服务器上的文件 右：将要发布的）──────────────────────┐ │
│ │ - A2PMainRouting:(Priority=50,PhonePrefix=86,Relay=V1)        │ │
│ │ + A2PMainRouting:(Priority=50,PhonePrefix=86,Relay=V1:70,V2:30)│ │
│ └──────────────────────────────────────────────────────────────┘ │
│                                         [确认发布] [取消]        │
└──────────────────────────────────────────────────────────────────┘
```

发布后弹窗变成进度：上传 → reload → 每个 Core 的加载结果（6.3），最多等 30 秒。

### 5.4 号码路由页面（单独页面、单独文件）

2026-12-01 确认：号码路由改动频繁、号码多，网关把号码路由拆到单独的文件 `conf/routing/number/{客户}_num_routingInfo.cfg`（网关已实现），选路逻辑不变（《号码路由单独文件设计》）。Portal 相应地：

- **规则页面（5.1）不再有号码层**，层的下拉只有二次、运营商、普通；客户文件里不再生成 `A2PNumberRouting`。
- **号码路由单独一个页面** `number-routing-v2.html`（菜单“号码路由”，替换旧的 `num-routing.html`），只读写号码文件，单独发布。
- 规则页面状态栏显示“号码路由 N 条规则、M 个号码 [去号码路由]”，让用户知道这一层在另一个页面。

号码页面的原则：**一条规则始终只占一行，号码不展开成行，也不塞进单元格**；号码另存一张表（`routing_rule_number`），单独分页查看。

```text
┌ 号码路由 ─────────────────────────────────────────────────────────────────────────────┐
│ 客户 [CUST8801 (8801) ▼]   号码 [8613800000001  ]  通道 [▼]   [查询]                      │
│ [新增规则] [从服务器导入] [预览并发布 (2 条待发布)]                                        │
│ 状态：已发布 2026-12-01 10:20 · 各 Core 已加载 ✓ · 共 3 条规则、12,381 个号码              │
├──┬────────────┬──────────────────┬────┬────────────┬───────┬──────┬────────────────┬──────┤
│# │国家        │号码              │优先│条件        │通道    │通道价│状态            │操作  │
├──┼────────────┼──────────────────┼────┼────────────┼───────┼──────┼────────────────┼──────┤
│1 │中国 等 3 国 │12,380 个 [查看]   │ 1 │            │V7(87) │0.020 │生效 12,380/12,380│✎ ⧉ 🗑│
│2 │香港        │1 个 [查看]        │ 5 │发送方 BANK  │V3(83) │0.025 │待发布           │      │
└──┴────────────┴──────────────────┴────┴────────────┴───────┴──────┴────────────────┴──────┘
```

- “号码”列只显示个数和“查看”，国家列显示号码涉及的国家（多于 1 个显示“中国 等 3 国”）。
- 状态列显示“生效 x/y”：发布后用 `HMGET routingInfo{Core}.Rules:{客户}_num number:0:{号码}:{优先级} …` 每批 1000 个核对，只统计个数；不一致时“查看”里能筛出未生效的号码。
- 查询栏的“号码”：输入一个号码，查出包含它的规则（`routing_rule_number.idx_file_number`），回答“这个号码现在走哪条号码路由”。
- 号码规则没有备份级（号码路由失败用普通层的备份），页面上没有“级”。
- 发布流程同第 6 节，区别：文件写到 `upload.routing.dst.dir/number/`；确认加载看 `config:files:{Core}:*` 的 `routingNumber.loadedAt`、`routingNumber.failed`；手工修改检查读 `config:file:routingNumber:{版本}`。`routing_rule.file_name` 存 `{客户}_num`，`routing_publish` 共用。
- 第一次在号码页面发布某个客户时，同时从客户文件去掉它的 `A2PNumberRouting`（一次 reload 一起生效，《号码路由单独文件设计》第 7 节）。

**查看号码弹窗**：

```text
┌ 规则 #1 的号码（共 12,380 个）────────────────────────────┐
│ 搜索 [86138      ]  国家 [全部 ▼]  [只看未生效]             │
│ 8613800000001  中国  生效                                   │
│ 8613800000002  中国  生效                                   │
│ …                                       < 1 2 3 … 248 >    │
│ [导出 txt]                                                  │
└────────────────────────────────────────────────────────────┘
```

后端分页（每页 50 个），可以按前缀搜索、导出全部。

**编辑号码**：编辑弹窗里号码不再是文本框直接放全部号码，改成：

| 操作 | 说明 |
|---|---|
| 追加 | 粘贴（每行一个，最多 5000 行）或上传 txt / csv |
| 删除这些号码 | 同上，给出要删的号码 |
| 全部替换 | 上传文件，替换这条规则的全部号码 |

上传后先给结果再保存：有效 n 个、重复 n 个（文件内重复、规则里已有）、格式错误 n 个（可下载错误行）、**和同文件其他号码规则同优先级冲突** n 个（同一个号码是同一个分组，同优先级会让整个文件加载失败，7 的第 2 条）。

**生成文件**：一条规则的号码按每 **200 个一行**拆开，每行是同一个 `Priority`、同一个 `Relay` 和条件的规则：

```text
A2PNumberRouting: (Priority=1,Number=8613800000001;…;8613800000200,Relay=V7)
A2PNumberRouting: (Priority=1,Number=8613800000201;…;8613800000400,Relay=V7)
```

拆开后的几行号码互不相同，属于不同分组，同一优先级不冲突；网关加载时同名多行合并（《路由配置说明》1.2），效果和写成一行相同。每行约 3KB，文件可读，差异也只落在改动的那几行上（号码按数字排序后再拆，追加或删除个别号码只影响相邻的一两行）。

**上限**：一个文件的号码总数先定 **5 万**，超了不能保存。依据：网关为每个号码在内存和 Redis `Rules` 里各建一项，reload 时间随号码数增长（实测 3002 个文件 × 50 条规则全量 reload 1.2 秒），5 万以上需要先在测试环境测 reload 时间和 Redis `Rules` 的大小再放开。

普通、二次层一条规则的前缀一般只有几个到几十个，不单独建表：列表折叠显示前 3 个，编辑时用文本框；超过 200 个前缀时保存提示考虑拆分。

### 5.5 页签二：通道反查

输入通道，列出用它的客户和规则：读 `config:file:routing:{版本}:channel`（客户列表和条数），点开一个客户读 `:channelRoutes` 的 `通道|客户`（明细）。用于“这个通道要下线，影响哪些客户”。号码路由的索引在 `config:file:routingNumber:{版本}:channel`、`:channelRoutes`，两份合起来显示。这两份索引已经覆盖新配置名（`buildChannelIndex` 用 `RuleSet.isRoutingKey`）。

### 5.6 页签三：发布记录

按文件列出 `routing_publish`：时间、人、结果、文件全文；可以对比任意两次；“回滚到这一版”= 用那一版的文本重新生成 DB 记录（全部标为待发布），再走 5.3。

## 6. 发布流程

### 6.1 生成文件

```text
# generated by portal 2026-12-01 10:20:31 admin, publish #123. Do not edit by hand: changes here are lost on the next publish from the portal.
CCBSSID: 8801
A2POPRouting: (Priority=10,Opid=860001,Sender=BANK,Relay=V3)
A2PMainRouting: (Priority=10,PhonePrefix=86138,ExcludeSender=BANK;PAY,Relay=C)
A2PMainRouting: (Priority=50,PhonePrefix=86,Relay=V1:70,V2:30)
A2PBackupRouting: (Priority=10,PhonePrefix=all,Relay=V9)
```

- **一条规则一行**：同一个配置名可以写多行，加载时合并（《路由配置说明》1.2）；一行一条便于看差异。
- 行的顺序 = 页面的排序（层 → 级 → 分组 → 优先级）。配置名：层 + 级 → `A2P{Sec|OP|空}{Backup{N}}Routing`（号码文件只有 `A2PNumberRouting`，5.4）；备份 1 级是 `...BackupRouting`，2 级起 `...Backup2Routing`（不写 `Backup1`）。
- 默认路由文件不写 `CCBSSID`。
- `remark` 写成规则上一行的 `#` 注释。

### 6.2 上传

沿用 `upload.routing.hosts` / `upload.routing.dst.dir` 和 SFTP：

1. 先上传为 `{文件}.portal.tmp`，再 `rename` 成正式文件名，避免网关读到写了一半的文件（网关还有 `ConfigFileStableCheckMs` 兜底）。
2. 现在 A、B 两台的 `conf` 是 NFS 共享，`upload.routing.hosts` 配一台即可；配多台时逐台上传，任何一台失败整次发布失败、不发 reload。
3. 这个客户还有旧的 `{客户}_OP_routingInfo.cfg` 时，同一次发布把它改名为 `.bak.{yyyyMMddHHmmss}`（它的规则已经导入到新文件，第 8 节），否则两个文件 `CCBSSID` 相同，只有一个生效。

### 6.3 reload 和确认生效

1. 记下发布时间 t，向 state Redis `PUBLISH channel:gmms:control RELOAD_ROUTING:-a`（和 smsui 的 `routingInfo -a` 是同一个命令）。旧的 telnet 7000 方式保留为配置项可选（`reload.routing.mode=redis|telnet`，第 11 节问题 4）。
2. 每 2 秒查一次所有 `config:files:CoreEngine*:*`：
   - `routing.loadedAt` ≥ t，且 `routing.failed` 里没有这个文件 → 这个 Core 成功；
   - `routing.failed` 里有这个文件 → 失败，显示原因（例如 `Priority` 重复、通道写错导致的格式错误），**网关保留这个文件的旧规则**；
   - 30 秒还没加载 → 超时，提示“可能某个 Core 没在运行或没收到 reload”。
3. 都成功后读各 Core 的 `Rules:{文件}`，逐条比较（5.1 的状态列）；比较一致才把 DB 记录改成 `status=0`、删除 `status=3` 的记录。失败或超时：DB 保持待发布，用户改完再发。
4. 写 `routing_publish`；成本高于报价的规则发钉钉（沿用旧的内容格式）。

### 6.4 防止覆盖服务器上的手工修改

- 发布前从 `config:file:routing:{当前版本}` 取这个文件当前在用的内容，和上一次 `routing_publish` 记录的内容比较（都按“配置名 → 规则列表”规范化后比较，忽略注释和空白）。
- 不一致说明有人在服务器上手工改过：弹窗显示差异，只能选“先导入服务器的版本”或“仍然覆盖”（覆盖要二次确认，记录在 `routing_publish.detail`）。
- 全局锁沿用 `routingFlagCache`（Portal 单实例）；另外同一个文件发布中时，其他人的编辑可以保存为待发布，但不能同时发布。

## 7. 保存时的检查

与网关加载时的检查一致（《路由配置说明》第 7 节），在 Portal 先拦下来，避免发布后整个文件加载失败：

| # | 检查 | 网关上的后果 |
|---|---|---|
| 1 | `Priority` 必填、1～100 | 文件加载失败 |
| 2 | 同一层、同一级、同一分组 `Priority` 不重复（一条规则多个分组时每个分组都要检查，包括待发布的其他规则） | 文件加载失败 |
| 3 | `Relay` 至少一个通道，通道在 `dc` 列表里；权重方式每个权重为正整数 | 通道不在 cm.cfg：WARN，MT 走备份 |
| 4 | 号码层必须有号码、只有主路由；运营商层必须有 `Opid` | 文件加载失败 |
| 5 | 前缀只有数字（`+` 去掉）或 `all`；号码只有数字；`Opid` 是整数 | 规则查不到 |
| 6 | `Sender` 和 `ExcludeSender` 没有相同的值（不区分大小写） | 文件加载失败 |
| 7 | `ExcludePhonePrefix` 的每一个都在某个 `PhonePrefix` 之下；`PhonePrefix=all` 时任意 | 文件加载失败 |
| 8 | 各个值里没有 `,`、`(`、`)`；多个值只能用 `;` 分隔 | 解析错位 |
| 9 | 只有备份级、没有对应的主路由前缀：**提示不拦**（新 MT 直接从备份 1 级选，能用） | — |
| 10 | 一个文件的号码总数不超过 5 万（5.4）；同一个号码在同一文件的号码规则里不重复使用同一优先级 | 文件过大 reload 变慢；优先级冲突时文件加载失败 |

## 8. 从服务器导入

用于第一次使用新页面、或服务器上的文件被手工改过（6.4）：

1. 读 `config:file:routing:{版本}` 里这个文件的内容，以及同一 `CCBSSID` 的 `{客户}_OP_routingInfo.cfg`（如果有）。**注意 `#` 注释不在 Redis 里**，导入后会丢；第一次发布时网关上的原文件会先被备份（6.2 的 rename 前另存为 `.bak.{时间}`）。
2. 新配置名直接转成 DB 记录。
3. 旧配置名（`A2P*RoutingRelay*`）按《路由配置说明》第 10 节自动转换，**给出预览，确认后才写 DB**：发送方 → `Sender` 规则 Priority 10，关键字 → Priority 20，前缀 → Priority 30；旧的 `Backup…RoutingRelay1～9` → 备份 2～10 级。转换后同组优先级冲突的标红，要求手工调整。
4. 提醒第 10 节第 2 条：旧的发送方路由不看号段长短，转换后只写在原前缀下的发送方规则可能被更长前缀的规则挡住，预览里列出这种情况（“86 下的 BANK 规则会被 86138 组挡住”）。
5. 导入写入的记录 `status=2`（待发布），用户检查后发布。
6. 客户文件里的 `A2PNumberRouting`、`_OP_` 文件里的 `A2PNumberRoutingRelay`（转成 `A2PNumberRouting`，优先级沿用原来的）导入到**号码路由页面**（`file_name={客户}_num`），不留在客户文件里；号码页面已有这个客户的号码文件时，以号码文件为准，客户文件里的只在预览里列出差异。
7. 发布前网关上的原文件先另存为 `{文件}.bak.{yyyyMMddHHmmss}`（2026-12-01 确认），备份失败不发布。

## 9. 接口和旧页面

新接口（`AdminController`，前缀 `/api/v1/admin/routing2`）：

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/files` | 文件列表：客户和默认文件、待发布条数、最近发布 |
| GET | `/rules?file=&country=&layer=&level=&channel=&sender=` | 规则 + 生效状态 + 单价 + 各 Core 加载结果 + `_warnings` |
| POST | `/rule/save` | 新增或修改（返回检查结果） |
| POST | `/rule/delete`、`/rule/revert` | 标记删除；撤销未发布的修改 |
| GET | `/preview?file=` | 生成的文件、与服务器上内容的差异、成本告警、手工修改检查 |
| POST | `/publish` | `{file, baseMd5, force}`，返回发布 id |
| GET | `/publish/status?id=` | 各 Core 的加载进度和结果 |
| POST | `/import` | `{file, confirm}`：先返回转换预览，`confirm=true` 写 DB |
| GET | `/channel?name=`、`/channel/routes?name=&customer=` | 通道反查 |
| GET | `/history?file=`；POST `/rollback` | 发布记录、回滚 |

旧页面：

- `routing.html`、`routing-noc.html`、`op-routing.html`、`num-routing.html` 及 `-noc` 版本：新页面上线后从菜单移除；接口 `/routing/edit`、`/routing/delete`、`/oprouting/add|edit|delete|active`、`/oprouting/num/*` 返回“已停用，请使用新路由页面”，**防止旧页面再写出旧配置名的文件、或再生成 `_OP_` 文件**。
- `/routing/showRoutingCompare`（`@Pass`，外部用）：改成新格式，见 9.1。
- `/routing/syncUnitPrice` 保留。
- 号码路由页面的接口同上，前缀 `/api/v1/admin/routing2/number`，另加 `/numbers?rule=&q=&page=&onlyInactive=`（分页查号码）、`/numbers/export?rule=`、`/numbers/upload`（`{rule, mode: append|delete|replace}`，返回有效 / 重复 / 错误 / 冲突个数）。

### 9.1 `showRoutingCompare` 的新格式

2026-12-01 确认改用新格式。代码库里没有找到调用方（`@Pass`，外部系统调用）；旧输出是 `[{ossid, prefix, routingType(1～24), vendor:[{ssid, ratio}]}]`，按前缀、类型给出通道和比例，用途看起来是外部按客户、国家核对路由通道（例如对价格）。

新格式（同一个 URL，参数不变 `?ssid=`，加可选参数 `numbers=true`）：

```json
{
  "ossid": 8801,
  "customer": "CUST8801",
  "defaultFile": "OTP_default",
  "loadedAt": "2026-12-01 10:20:31",
  "rules": [
    {"layer": "main", "level": 0, "groups": ["86", "852"], "priority": 10,
     "sender": "BANK", "keywordId": null, "excludeSender": null, "excludeKeywordId": null, "excludePhonePrefix": null,
     "template": null,
     "relay": {"mode": "weight", "vendors": [{"ssid": 81, "name": "V1", "ratio": 70}, {"ssid": 82, "name": "V2", "ratio": 30}]},
     "source": "CUST8801 A2PMainRouting #2"},
    {"layer": "number", "level": 0, "numberCount": 12380, "priority": 1,
     "relay": {"mode": "single", "vendors": [{"ssid": 87, "name": "V7", "ratio": 100}]},
     "source": "CUST8801_num A2PNumberRouting #1"}
  ]
}
```

- **数据取网关实际在用的规则**（Redis `routingInfo{Core}.Rules:{客户}` 和 `Rules:{客户}_num`，取第一个已加载的 Core），不是 Portal 待发布的草稿；外部系统看到的就是正在生效的路由。
- 同一条规则（`source` 相同）的多个分组合成一项 `groups`；`relay.mode`：`single`、`weight`（`ratio` 是权重）、`rr`（轮流，`ratio` 为空）。
- 号码层默认只给 `numberCount`，`numbers=true` 时给 `numbers` 数组（号码多时响应很大，外部按需取）。
- 不含默认文件的规则，只给 `defaultFile` 名字；需要时外部用 `?file=OTP_default` 再取（同一接口加可选参数 `file`）。
- 上线前在 Portal 访问日志里查调用方（`showRoutingCompare` 的来源 IP），通知对方改；旧格式不再提供。

## 10. 测试用例

| # | 用例 | 预期 |
|---|---|---|
| P-01 | 新增普通主路由 `86 / P10 / V1`，发布 | 文件一行 `A2PMainRouting: (Priority=10,PhonePrefix=86,Relay=V1)`；各 Core `Rules` 有 `main:0:86:10`；状态“生效” |
| P-02 | 同组再加 `P10` | 保存被拒，提示本组已用优先级 |
| P-03 | 一条规则 `86;852`，另一条 `852 / P10` | 保存被拒（852 组冲突） |
| P-04 | 权重 `V1:70,V2:30`，V2 价格高于客户价 | 预览显示成本告警；发布后发钉钉；`Rules` 里 `81:70,82:30` |
| P-05 | 轮流 `V1,V2` | 文件 `Relay=V1,V2` |
| P-06 | 备份 1、2、10 级 | 配置名 `A2PBackupRouting`、`A2PBackup2Routing`、`A2PBackup10Routing`，没有 `Backup1` |
| P-07 | 运营商层 `860001`、国家级 `860000`、`-2` | `A2POPRouting`；国家列分别是中国移动 / 中国 / 全部 |
| P-08 | （号码页面，P-08～P-08h 同）上传 3 个号码 | `A2PNumberRouting: (Priority=..,Number=a;b;c,..)`；号码层不能选备份级 |
| P-08b | 上传 12,380 个号码（含重复、格式错误、带 `+`） | 上传结果列出有效 / 重复 / 错误个数；列表一行，显示“12,380 个号码”；文件按 200 个一行共 62 行，同一 Priority；发布后“生效 12,380/12,380” |
| P-08c | 查看号码弹窗搜索 `86138`、只看未生效、导出 | 后端分页；导出个数与规则一致 |
| P-08d | 另一条号码规则同优先级包含其中一个号码 | 上传结果提示冲突 1 个，不能保存 |
| P-08e | 追加 1 个号码后预览 | 差异只有 1～2 行 |
| P-08f | 查询栏输入一个号码 | 列出包含它的规则 |
| P-08g | 文件号码总数超过 5 万 | 不能保存 |
| P-08h | 号码页面第一次发布一个客户文件里有 `A2PNumberRouting` 的客户 | 号码文件写到 `number/`，客户文件去掉 `A2PNumberRouting`，一次 reload；`routingNumber.result=ok`；号码选路结果不变 |
| P-08i | 规则页面（5.1） | 层的选项没有号码层；状态栏显示号码路由条数并能跳转 |
| P-29 | `showRoutingCompare?ssid=8801`，加 / 不加 `numbers=true`，`file=OTP_default` | 按 9.1 输出，内容与 Redis `Rules` 一致 |
| P-30 | 导入前网关上的原文件 | 发布后 `conf/routing/` 有 `{文件}.bak.{时间}`，内容与原文件逐字相同 |
| P-09 | 二次路由 | `A2PSecRouting`；页面提示客户需开 `smsOptionNeedSupportSecondRouting` |
| P-10 | 发送方 + 排除发送方相同 | 保存被拒 |
| P-11 | `PhonePrefix=86,ExcludePhonePrefix=852` | 保存被拒；`86170` 可以保存 |
| P-12 | 内容模板 + 只对发送方替换 | 文件带 `ReplaceContentByTemplate=tpl_A,IsReplaceTemplateBySender=true`；`Rules` JSON 有这两个键 |
| P-13 | 删除一条后发布 | 文件没有这行；`Rules` 没有这个字段；DB 记录删除 |
| P-14 | 修改后撤销 | 回到已发布内容，`status=0` |
| P-15 | 通道在 `dc` 里但网关 cm.cfg 没有（模拟） | 发布成功；状态“通道不在 cm.cfg”（`Relay=-1`） |
| P-16 | 服务器上手工改了文件再发布 | 提示差异，必须选导入或二次确认覆盖 |
| P-17 | 一个 Core 停着时发布 | 其他 Core 成功，30 秒后这个 Core 超时；DB 保持待发布 |
| P-18 | 绕过前端检查提交重复优先级（直接调接口） | 后端同样拒绝 |
| P-19 | 导入只有新配置名的文件 | DB 记录和文件一一对应；不改内容直接发布，`Rules` 不变 |
| P-20 | 导入旧配置名的文件（发送方、关键字、前缀、`BackupRoutingRelay1`） | 预览按第 8 节转换；冲突标红；确认后发布，旧名 WARN 消失 |
| P-21 | 导入时同 ssid 有 `_OP_routingInfo.cfg` | 两个文件的规则合并；发布后 `_OP_` 文件改名为 `.bak.*`，日志不再有 `same CCBSSID` |
| P-22 | 默认路由文件 `OTP_default` | 文件没有 `CCBSSID`；`Rules:OTP_default` 的 `_file` 为 `default of service type OTP` |
| P-23 | 两人同时发布同一文件 | 后一个被拒（发布中） |
| P-24 | 回滚到上一版 | 生成的文件与那一版逐字相同（注释行除外的生成头） |
| P-25 | 通道反查 V1 | 列出客户和条数，与 `config:file:routing:{版本}:channel` 一致 |
| P-26 | 旧接口 `/routing/edit`、`/oprouting/add` | 返回已停用，服务器上的文件不变 |
| P-27 | 国家码 1 的规则 | “查看单价”弹窗显示美、加两套价格 |
| P-28 | 发布后用 routetest 发 MT 验证 | `[MT-ROUTE]` 日志的 `file / prefix / priority` 与页面这条规则一致 |

## 11. 待确认的问题

2026-12-01 确认：1、2、3、4 按建议；5 放第二期；6 用新格式；7 编辑和发布都只给 `role=1`（其他管理员只能查看）；8 按建议备份；9 号码路由单独文件、单独页面。

| # | 问题 | 建议 |
|---|---|---|
| 1 | 编辑方式：**DB 规则表 + 生成文件**（本稿），还是页面直接编辑文件文本（带语法检查） | 规则表：能做逐条状态、单价、检查、通道反查；文本编辑适合高级用户，可以以后加“查看文件”只读视图 |
| 2 | 保存后**立即发布**（旧页面的做法），还是**攒多条再一起发布**（本稿） | 一起发布：一个客户改多条时只 reload 一次，发布前能看差异和成本告警 |
| 3 | 运营商、号码路由并进这个页面，旧的 `op-routing`、`num-routing` 页面下线 | 必须并：同一 `CCBSSID` 只能有一个文件生效 |
| 4 | reload 方式：直接 `PUBLISH channel:gmms:control`（Portal 已连 state Redis），还是沿用 telnet 7000 | Redis：不依赖 smsui 在运行，也不需要 `reload.routing.hosts`；telnet 作为配置可选 |
| 5 | 路由试算（输入号码、发送方、关键字、运营商，显示会命中哪条规则和各级备份）放第一期吗 | 放第二期：要在 Portal 里复刻网关的选路逻辑，容易和网关不一致；第一期用 P-28 的方式验证 |
| 6 | `/routing/showRoutingCompare`（`@Pass`，外部系统在用）要不要保持旧的输出格式 | 已确认：用新格式（9.1） |
| 7 | 编辑和发布权限：所有管理员，还是只有 `role=1` | 查看所有管理员，发布限 `role=1`（和同步价格一致） |
| 8 | 第一次导入后会丢失原文件里的 `#` 注释（历史注释掉的规则） | 已确认：原文件先备份为 `.bak.{时间}`（第 8 节第 7 条）；需要保留的说明在导入后填到“备注” |
| 9 | 号码路由改动频繁、号码多 | 已确认：网关拆出单独的号码文件，Portal 单独的号码路由页面（5.4，《号码路由单独文件设计》） |

## 12. 实现（第一期）

Portal 目录不在 git 里，下面的文件都在 `portal/` 下。

### 12.1 文件

| 部分 | 文件 |
|---|---|
| 建表 | `db/2026-12-01-routing-v2.sql`：`routing_rule`、`routing_rule_number`、`routing_publish`（4.2；分组列叫 `group_keys`，`groups` 是 MySQL 8 的保留字） |
| 实体、Mapper | `quicklaunch-persistence`：`entity/RoutingRule.java`、`entity/RoutingPublish.java`、`mapper/RoutingRuleMapper.java`（+ `mapper/xml/RoutingRuleMapper.xml`）、`mapper/RoutingPublishMapper.java` |
| 文件文本、检查 | `quicklaunch-service/.../service/routing2/RoutingText.java`（配置名、生成文件、号码每 200 个一行、解析和旧配置名转换、规范化比较）、`RuleChecker.java`（第 7 节） |
| 网关访问 | `routing2/GatewayRedis.java`（读 `Rules`、`config:files`、`config:file`，发 reload）、`routing2/GatewayFiles.java`（SFTP 写临时文件再 `mv -f`、第一次发布 `cp -p` 备份、`_OP_` 文件改名） |
| 服务 | `service/IRoutingV2Service.java`、`service/impl/RoutingV2ServiceImpl.java` |
| 接口 | `quicklaunch-web/.../controller/RoutingV2Controller.java`（`/api/v1/admin/routing2/*`）；`AdminController`：旧的写接口返回 `Result.ROUTING_V1_DISABLED`（505），`/routing/showRoutingCompare` 改为 9.1 的格式（新增可选参数 `file`、`numbers`） |
| 页面 | `app/html/routing-v2.html` + `scripts/routing-v2.js`（规则 / 通道反查 / 发布记录）、`routing-v2-edit.html` + `.js`、`number-routing-v2.html` + `.js`、`number-routing-v2-edit.html` + `.js`、共用 `scripts/routing-v2-common.js`；`scripts/desktop.js` 的菜单改指新页面，去掉“op路由配置管理”（运营商路由是规则页面的一层） |
| 测试 | `quicklaunch-web/src/test/java/com/liugh/routing2/RoutingTextTest.java`（7 个）、`.../service/impl/RoutingV2ServiceStaticTest.java`（3 个） |

### 12.2 部署

1. 执行 `db/2026-12-01-routing-v2.sql`。
2. 配置（`application-*.properties`，都有默认值）：

   | 配置 | 默认 | 说明 |
   |---|---|---|
   | `routing.v2.redis` | `primary` | 连着网关 state Redis 的那个连接：`primary`（`spring.redis.primary.*`）或 `secondary` |
   | `routing.v2.reload` | `redis` | `redis`：`PUBLISH channel:gmms:control RELOAD_ROUTING:-a`；`telnet`：旧方式，`reload.routing.hosts` 的 7000 端口 |
   | `upload.routing.hosts` / `passwords` / `dst.dir` | 旧配置 | 写文件的机器；conf 用 NFS 共享时配一台即可 |
   | `dingding.notice.url` | 旧配置 | 成本高于报价的告警 |

3. 网关要先升级到支持号码文件的版本（`546e48c`），再用号码路由页面发布。
4. 上线后每个客户第一次使用：规则页面、号码路由页面各点一次“从网关导入”，检查后发布（第一次发布要勾选“确认覆盖”，原文件备份为 `.bak.{时间}`）。

### 12.3 验证

- 在测试服务器 A 上用 JDK 17 `javac -source 8 -target 8` 编译新增和改动的类（不上传 `src/main/resources`）。整棵源码树因为 lombok 1.16 不能在 JDK 17 上运行而编不全；`UnitPriceResponse`（lombok `@Data`）在 A 上用一个带 getter 的同名类代替，只用于这次编译；`AdminController` 剩下的错误都是 lombok 生成的 `log` 和 `Quotation` 的 setter，和改动无关。
- 10 个单元测试通过：配置名和级别互转、生成文件（排序、备注、模板、CCBSSID）、1.2 万个号码拆成 62 行、旧配置名转换、规范化比较、第 7 节的检查、Rules 解析成 9.1 的格式、加载结果判断。
- 测试服务器上的 Redis 格式和代码一致：`config:effective:modules` 是 `CoreEngine1:0`，`config:files:*` 有 `routing.loadedAt`、`failedAt`，`config:file:cm:{版本}` 的块是 JSON。
- 测试服务器上的端到端验证（2026-12-01）：没有部署整个 Portal，用一个独立的预览服务 `RoutingPreviewServer`（A 的 19528 端口，HTTP Basic：`rt` 是 role=1，`rtview` 是 role=0；数据库 `routing_preview`；页面是 `app/` 的静态文件），它直接调用新的 `RoutingV2Controller` / `RoutingV2ServiceImpl`，连测试网关的 state Redis，文件用 `upload.routing.hosts=local` 写本机的 `conf/routing`（A、B 共享）。客户和通道取网关在用的 cm.cfg，国家、运营商、单价是几行测试数据。网关先升级到 `546e48c`（旧 jar `a2p.jar.20261201c`）。
  - 通过接口把页面的操作走了一遍，并对照网关上的文件和三个 Core（A 的 CoreEngine1，B 的 CoreEngine2、3）的 `Rules`：保存时的各项检查、按匹配顺序排列、成本告警、首次发布确认覆盖并备份原文件、各 Core 加载确认、生效状态、修改 / 删除 / 撤销、差异、手工修改检查、号码 1.2 万个的上传检查（错误行、重复、同号码同优先级冲突）、号码文件按 200 个一行发布、号码分页 / 搜索 / 只看未生效 / 导出 / 按号码查规则、`showRoutingCompare` 新格式、通道反查、旧配置名导入、默认路由文件、找不到客户时拒绝、回滚。48 项里 46 项通过；没通过的 2 项是验证脚本选错了文件（`RTMK1` 当时正被人手工使用，脚本的预期不成立，并且覆盖了它，已用备份恢复）。
  - 验证中发现并修正：找不到客户时仍会发布出空文件（现在预览和发布都拦下：找不到客户、一条规则都没有）；回滚时丢了备注、按行拆开的号码规则没有合并回一条（`RoutingText.parseText`、号码规则合并）。
  - 测试环境的号码文件很少时，删掉一个号码文件就超过 `ReloadCustomerMaxRemovePercent`（20%），整次 `RELOAD_ROUTING` 被拒，直到重启 Core 或把文件放回。线上号码文件多时不会遇到，但号码路由页面以后如果提供“删除整个号码文件”，要考虑这一点。
  - 没在浏览器里点过页面；19528 端口外网没有放开（验证走 SSH 隧道）。

### 12.4 和设计的差别、没做的

- 发布后确认加载：不比较 Portal 和网关的时钟，而是记下 reload 前各 Core 的 `routing.loadedAt` / `failedAt`，变了就是这次 reload 的结果。
- 关键字、内容模板是输入框（设计里的下拉要读 contentTemplate 在 Redis 里的内容，第二期）。
- 号码的增删不能“撤销”，规则字段可以；要退回号码用“回滚到某次发布”。
- 号码文件第一次发布时去掉客户文件里的 `A2PNumberRouting`：从网关读原文件、去掉这些行、备份后写回；失败不影响号码路由（有号码文件时它不生效）。
- 路由试算：第二期（第 11 节问题 5）。
- 2026-12-10 上线前的优化（发布失败时恢复网关上的文件、Portal 重启时的发布记录和进度框、同时修改的冲突检查）见 `portal/docs/Portal新版路由页面优化.md`。
- 2026-12-10 支持多套网关（各管各的客户，按 `customer_info.site` 区分）：见 `portal/docs/Portal路由页面多网关设计.md`。
