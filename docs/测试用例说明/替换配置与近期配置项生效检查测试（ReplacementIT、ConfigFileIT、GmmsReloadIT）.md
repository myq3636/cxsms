# 替换配置与近期配置项生效检查测试（ReplacementIT、ConfigFileIT、GmmsReloadIT）

> 日期：2026-12-07。范围：
>
> | 部分 | 内容 | 设计 |
> |---|---|---|
> | A | 发送方替换、通道侧模板的排除客户和发送方（`ExcludeOssid`、`ExcludeSenderAddress`） | 《发送方替换排除客户设计》 |
> | B | 发送方替换的 sender 池（`ReplaceTo` 多值、权重、号段、`PoolMode`） | 《发送方替换sender池设计》 |
> | C | 通道模板替换的内容透传（`KeywordId`、`ExcludeKeywordId`、`PassThrough`、`NoCodePassThrough`） | 《通道模板替换内容透传设计》 |
> | D | 模板验证码取第几次（`SMSOptionTemplateCodeIndex`、`SMSOptionTemplateCodeRegex` 捕获组），和 C 一起用 | 《模板验证码指定第几次匹配设计》 |
> | E | 前几次列出的配置项（《近期配置功能测试》F1～F14）：**怎么确认配置在模块里生效了** | 《配置文件生效内容写入Redis设计》、《配置项说明》 |
>
> A～D 的功能已由 `ReplacementIT` 覆盖（2026-12-01 185 项全部通过，见《替换功能测试（ReplacementIT）》4.11～4.14、《模板与发送方替换增强全量用例清单》）。这份文档把功能点列全，对上已有的用例号，并补上**还没覆盖的用例**和**生效检查**。
>
> 现状分三类：**已有**（写出套件和检查号）、**待补**（要新写进回归，第 4 节写了放哪个套件）、**测试环境**（在测试服务器上按步骤手工做；测试服务器现在在用，等可以用时再做）。

## 1. 功能点清单

### 1.1 A. 排除客户、排除发送方

| # | 功能点 | 配置 | 生效方式 |
|---|---|---|---|
| A1 | `ExcludeOssid`：`Ossid=-1` 的规则不用于列出的客户，跳过后按顺序继续找（同前缀其他规则 → 更短前缀 → `all`） | `senderReplacement.cfg`、`vendorTemplateReplacement.cfg` | `RELOAD_PHONE_PREFIX`（`senderReplacement -a`）/ `RELOAD_VENDOR_REPLACE`（`vendorContentRP -a`） |
| A2 | `ExcludeSenderAddress`：`SenderAddress=all` 的规则不用于列出的发送方（区分大小写） | 同上 | 同上 |
| A3 | 两个字段同时写，效果叠加 | 同上 | 同上 |
| A4 | 查找顺序：前缀最长优先 → 本客户规则先于 `Ossid=-1` → 列了发送方的先于 `all` → 写的顺序 | 同上 | 同上 |
| A5 | 完全相同的规则：用前一条，WARN“永远用不到”（P1）；发送方重叠：按写的顺序，不提示（P2） | 同上 | 加载时 |
| A6 | `Ossid`/`Rssid` 不是整数（写了名称）：丢弃规则，WARN（P3） | 同上 | 加载时 |
| A7 | 字段写错位置（`ExcludeOssid` 在具体客户规则或客户侧块里、`ExcludeSenderAddress` 在具体发送方规则上）：忽略字段，WARN；排除名单里非数字项：丢这一项，WARN | 同上 | 加载时 |
| A8 | 客户侧（客户开 `SMSOptionAdvancedSenderReplacement`，`Rssid=-1` 的块）、通道侧（通道开这个开关）、通道侧模板三处同一套规则 | cm 开关 + 文件 | `RELOAD_CUSTOMER` + 文件 reload |

### 1.2 B. sender 池

| # | 功能点 | 配置 |
|---|---|---|
| B1 | `ReplaceTo=A\|B\|C` 等概率 | `senderReplacement.cfg` |
| B2 | `A:70\|B:30` 按权重，不写权重当 1 | 同上 |
| B3 | 号段项 `855%4`、`1586666-1586669%4`，可和普通发送方混写 | 同上 |
| B4 | `PoolMode=random`（默认）每条随机；`PoolMode=recipient` 同一接收号码总是同一个（号段项也按号码哈希生成），跨模块、重启不变 | 同上 |
| B5 | 只写一个值（没有 `\|`、不是号段、没写 `PoolMode`）：原样当发送方，`A:0` 也原样 | 同上 |
| B6 | 加载检查：空项、重复项去掉；权重非正整数、号段写错的项去掉；一项不剩整条规则不用；`PoolMode` 写错按 random；都打 WARN | 同上 |
| B7 | 长短信：客户侧客户自己分段发时要配 `recipient`；通道侧在拆分前整条做一次，各段相同 | 同上 |
| B8 | 改道：备份通道按自己的块重新选（random 可能变，recipient 不变）；RMQ 重发单段保留第一次的发送方；给客户的 DR 还原客户原发送方 | 同上 |
| B9 | 和排除条件一起用 | 同上 |
| B10 | 加载日志 `... loaded (block ssid N), sender pool [...]`；选中时 DEBUG `[SENDER-POOL]` | — |

### 1.3 C. 通道模板内容透传

| # | 功能点 | 配置 |
|---|---|---|
| C1 | `KeywordId`：内容命中其中之一才用这条，不命中跳过 | `vendorTemplateReplacement.cfg` + `contentTemplate.cfg` 关键字 |
| C2 | `ExcludeKeywordId`：命中则跳过，继续找 | 同上 |
| C3 | `PassThrough=true`：命中即原样发出，不再找；可不写 `TemplateId` | 同上 |
| C4 | `NoCodePassThrough=true`：取不到验证码时原样发，不回 10503；默认仍 10503 | 同上 |
| C5 | 判断用客户原文（客户侧处理、客户侧模板之后）；关键字的 `English:`、`UNICODE:` 行是正则 | 同上 |
| C6 | 透传后通道长度控制、名单、`Foreword`、拆分照常 | 同上 |
| C7 | 改道：按备份通道的块从客户原文重新判断 | 同上 |
| C8 | 加载检查：`PassThrough` + `TemplateId` → 透传、WARN；`KeywordId` 与 `ExcludeKeywordId` 相同 → 规则不用；关键字不存在 → 当不命中、WARN；`PassThrough` 值写错按 false；两条只差关键字不算重复 | 同上 |
| C9 | `RELOAD_CONTENT_TEMPLATE` 改关键字正则，下一条起生效（不用 reload 通道模板文件） | `contentTemplate.cfg` |
| C10 | 新字段只对 `ContentReplacement`；`SenderReplacement` 写了 WARN、不用 | `senderReplacement.cfg` |
| C11 | 日志 `[VENDOR-TPL] rssid=N not replaced: pass-through by ...`、`... no code in the text, sent as it is by ...` | — |

### 1.4 D. 验证码取第几次（相关）

| # | 功能点 | 配置 |
|---|---|---|
| D1 | `SMSOptionTemplateCodeIndex`：`2`、`-1`；次数不够退回第一个；一个都没有 10503 | cm.cfg 客户 |
| D2 | 按接收号码前缀 `(prefix=62,value=2);(prefix=all,value=1)`，最长前缀优先 | 同上 |
| D3 | `SMSOptionTemplateCodeRegex` 有捕获组时取第 1 组；组为空的匹配不算；正则写错 WARN、用默认 | 同上 |
| D4 | 客户侧、通道侧模板都按发 MT 的客户的配置取 | 同上 |

### 1.5 E. 近期配置项：怎么确认生效

GmmsConfig 每次启动和 reload 后写到 state Redis 的 `config:effective:{模块}:{NodeID}`（文件里写了的项 + `_meta.*`，含 `_meta.reloadResult`、`_meta.pendingRestart`）；reload 日志 `GmmsConfig reload completed. ... changed=, applied=, restartRequired=, unknown=`。其他配置文件写到 `config:files:{模块}:{NodeID}` 和 `config:file:{名称}:{版本}`。

| # | 配置项 | 生效方式 | 怎么看配置到了模块 | 怎么看功能在起作用 |
|---|---|---|---|---|
| E1 | `StreamWriteBatchDefault`、`StreamWriteBatchMaxWaitMs`、`StreamWriteBatchMax`、`StreamWriteBatchInFlight` | 热加载 | reload 日志 `applied` 含这些 key；`HGET config:effective:CoreEngine1:{N} StreamWriteBatchDefault` | 各主库 `INFO commandstats` 的 evalsha 次数 / 写入条数明显下降 |
| E2 | cm `StreamWriteBatch`、`StreamWriteBatchMaxWaitMs` | `RELOAD_CUSTOMER` | `HGET config:file:cm:{版本} {客户}` 的 JSON 里有这个 key | 同上，只看这个客户的流 |
| E3 | `CoreRoutedBatchProduce` | 热加载 | 同 E1 | Core 日志 `STREAM-PUT ... batch=`（打开时有，关掉后没有） |
| E4 | `CoreOutboxBatchClaim` | 热加载 | 同 E1 | report 主库 evalsha 次数；结果处理耗时 |
| E5 | `EarlyDr.Enable`；通道 `SMPPSubmitPendingRedisTimeoutSeconds` | 热加载 / `RELOAD_CUSTOMER` | 同 E1 / E2 | Redis `dr:early:*` 有条目；`[VDR-DROP]` 只在两次都找不到时出现 |
| E6 | WDQ 标记（`DRClearTime` 决定保留时间） | 模块属性，重启 | — | 写 WDQ 后 `drl:wdq:{outMsgId}` 存在、TTL 约 到有效期 + 48 h；最终 DR 后消失 |
| E7 | `MQM.ExpiredMessageBatchSize` | 热加载 | MQM 的 `config:effective:MQM...` | MQM trace 日志 `getExpiredMessage->sqlStr` 里 `limit 500` |
| E8 | `Redis_RetrieveRedisInterval` | **重启** | reload 日志 `restartRequired` 含它，`_meta.pendingRestart` 列出它；重启后 `pendingRestart` 清空 | MT 提交 30 分钟后 `drl:*` 消失、WDQ 有行、`drl:wdq:*` 有标记 |
| E9 | `RedisStreamConsumer.CoreResult.WorkerCorePoolSize` / `WorkerMaxPoolSize` | 热加载 | 同 E1 | `jstack` 里 CoreResult 线程数；结果流积压 |
| E10 | `Redis_master_*`、`Redis_slave_*`、`Redis_submit/report_masters/slaves` | **重启**（改主库列表前队列要空） | 同 E8 | 各模块启动日志连接的主库；每个主库 `INFO keyspace` 有分片的流 |
| E11 | cm `ChlIsSupportDeliveryReport: No` | `RELOAD_CUSTOMER` | 同 E2 | 抓包 `registered_delivery=0`；客户立即收到 DELIVERED |
| E12 | `ModuleRegistryEnable`；`bin/a2pctl.sh` | 重启 | 同 E8 | `a2pctl.sh status` 能列出模块和分片 |
| E13 | `senderReplacement.cfg`（A、B） | `RELOAD_PHONE_PREFIX` | `HGET config:files:CoreEngine1:{N} phonePrefix.version`、`phonePrefix.result=ok`；`config:file:phonePrefix:{版本}` 里规则原样（池、`Exclude*`） | 加载日志、发送方 |
| E14 | `vendorTemplateReplacement.cfg`（A、C） | `RELOAD_VENDOR_REPLACE` | `vendorTemplate.version`、`config:file:vendorTemplate:{版本}` | `[VENDOR-TPL]` 日志、内容 |
| E15 | `contentTemplate.cfg` 关键字（C9） | `RELOAD_CONTENT_TEMPLATE` | `contentTemplate.version`，`config:file:contentTemplate:{版本}` 的行 | 新正则命中 |
| E16 | cm `SMSOptionTemplateCodeIndex` / `Regex`（D） | `RELOAD_CUSTOMER` | 同 E2 | `[TEMPLATE] ... = match N of M` |

## 2. A～D 的用例

### 2.1 已有（ReplacementIT，配置细节见《替换功能测试（ReplacementIT）》）

| 功能点 | 用例 |
|---|---|
| A1～A4、A8 | SR-14～SR-20、SR-27、SR-28；通道侧模板 VT-11～VT-13 |
| A5～A7（含 WARN） | SR-21～SR-26、SR-29、SR-21w、SR-23w～26w；VT-14、VT-15 |
| A reload | SR-30、VT-16 |
| B1～B6、B9 | SP-01～SP-05、SP-11a～c、SP-12、SP-13、SP-14 |
| B7、B8 | SP-06、SP-07、SP-08；RMQ 重发分段、DR 还原：PR-01、PR-02、SR 组 |
| B reload | SP-15 |
| C1～C7 | VP-01～VP-12 |
| C8、C10 | VP-13a～c、VP-15 |
| C9 | VP-14 |
| D1～D4 | TC-01～TC-19 |

### 2.2 待补

| 编号 | 功能点 | 场景 | 步骤 | 预期 |
|---|---|---|---|---|
| RX-01 | B4 | recipient 模式跨实例稳定 | 同一条规则解析出两个 `SenderPool` 实例（模拟两个模块 / 重启），对同一组 20 个号码各选一次 | 两次结果逐个相同 |
| RX-02 | B3、B4 | recipient 模式的号段项 | `ReplaceTo=855%4,PoolMode=recipient`，同一号码发 5 条，另一号码 5 条 | 同一号码 5 条完全相同（855 + 4 位）；两个号码一般不同 |
| RX-03 | B5 | 一个值里有 `:` | `ReplaceTo=A:0`（不是池） | 发送方就是 `A:0`，没有 WARN |
| RX-04 | B2 | 不写权重当 1 | `A:3\|B`，200 条 | A 约 150（120～180），B 约 50 |
| RX-05 | A3 | 两种排除叠加 | `Ossid=-1,SenderAddress=all,ExcludeOssid=871,ExcludeSenderAddress=VIP1`，后面一条 all 规则 | 871 发 OTHER、873 发 VIP1：都用后一条；873 发 OTHER 用这条 |
| RX-06 | A1、C3 | 透传规则带排除客户 | `KeywordId=MKT,PassThrough=true,ExcludeOssid=904`，后面 `T1` | R904 发 promo：替换（透传规则对它跳过）；R906：原样 |
| RX-07 | C5 | 关键字 UNICODE 行 | `[MKT]` 加 `UNICODE: 优惠`，UCS2 内容 `优惠 1234` | 透传 |
| RX-08 | C4 | `NoCodePassThrough` 不救模板缺失 | `TemplateId=NOPE,NoCodePassThrough=true`，内容 `otp 1234` | 不发，DR 10503（模板缺失是配置错） |
| RX-09 | C8 | `PassThrough` 写错值 | `PassThrough=yes` 加 `TemplateId=T1` | 按 false：替换成 T1，WARN |
| RX-10 | C8 | 两条只差关键字不算重复 | `(KeywordId=MKT,TemplateId=T2,...)`、`(KeywordId=BANK,TemplateId=T2,...)` 其余相同 | 没有“永远用不到”的 WARN；bank 内容用第二条 |
| RX-11 | B、C | HTTP 通道 | 通道侧池、透传规则配在 HTTP 通道上 | 发给 HTTP 供应商的发送方 / 内容和 SMPP 一样 |
| RX-12 | B8 | 客户侧池 + 客户的 DR | 客户侧 `A\|B` 替换后，通道回 DR | 客户 DR 里的发送方是客户原来的 |

### 2.3 测试环境

| 编号 | 检查 | 方法 | 预期 |
|---|---|---|---|
| RM-01 | 池加载日志 | `senderReplacement.cfg` 写一个池，`senderReplacement -a` | Core 日志 `... loaded (block ssid N), sender pool [...] random` |
| RM-02 | 透传日志 | `vendorTemplateReplacement.cfg` 加透传规则，`vendorContentRP -a`，发一条命中关键字的 MT | `[VENDOR-TPL] rssid=N not replaced: pass-through by ...`，供应商收到原文 |
| RM-03 | 各 Core 用同一版本 | 两台的每个 Core 都 reload 完后 | `config:files:CoreEngine*:*` 的 `phonePrefix.version`、`vendorTemplate.version` 都相同；`config:file:phonePrefix:*` 只剩一个版本 |
| RM-04 | 验证码下标 | 测试客户加 `SMSOptionTemplateCodeIndex: 2`，`customer -a`，发 MT | `[TEMPLATE] ... code ... = match 2 of 2` |
| RM-05 | recipient 跨模块 | 同一号码的 MT 分别由 CoreEngine1、CoreEngine3 处理（不同分片的客户） | 发送方相同 |

## 3. E 的用例（生效检查）

### 3.1 待补（自动化）

| 编号 | 功能点 | 场景 | 步骤 | 预期 | 放进 |
|---|---|---|---|---|---|
| GE-01 | E1、E3、E4、E7、E9 | 新热加载项都在白名单 | GmmsConfig 改 `StreamWriteBatchDefault`、`StreamWriteBatchMaxWaitMs`、`StreamWriteBatchMax`、`StreamWriteBatchInFlight`、`CoreRoutedBatchProduce`、`CoreOutboxBatchClaim`、`MQM.ExpiredMessageBatchSize`、`EarlyDr.Enable`、`RedisStreamConsumer.CoreResult.WorkerMaxPoolSize`，发 `RELOAD_GMMS_CONFIG` | reload 日志 `applied` 含全部 9 个，`unknown=0`、`restartRequired=0`；`getCommonProperty` 读到新值 | GmmsReloadIT |
| GE-02 | E1 | 生效内容写到 Redis | 同上 | `config:effective:{模块}:{N}` 里这些 key 是新值，`_meta.reloadResult` 成功，`_meta.loadedAt` 更新 | GmmsReloadIT |
| GE-03 | E8、E10 | 重启项只提示 | 改 `Redis_RetrieveRedisInterval`、`Redis_report_masters`，reload | `restartRequired` 含两个 key，`_meta.pendingRestart` 列出；运行中的值不变（DrLookup 仍按旧间隔） | GmmsReloadIT |
| GE-04 | E9 | 线程池真的变了 | `CoreResult.WorkerMaxPoolSize` 10 → 20，reload | `ResultStreamConsumer` 的线程池 `maximumPoolSize` 变成 20 | GmmsReloadIT |
| GE-05 | E2、E11、E16 | cm 新项进 Redis | cm 客户加 `StreamWriteBatch: 1`、`ChlIsSupportDeliveryReport: No`、`SMSOptionTemplateCodeIndex: 2`，`RELOAD_CUSTOMER` | `config:file:cm:{新版本}` 里这个客户的 JSON 有三个 key，写法和文件相同；`cm.result=ok` | ConfigFileIT |
| GE-06 | E13 | 池、排除字段进 Redis | `senderReplacement.cfg` 写池 + `ExcludeOssid`，`RELOAD_PHONE_PREFIX` | `config:file:phonePrefix:{版本}` 里规则原样，`phonePrefix.result=ok`；旧版本删除 | ConfigFileIT |
| GE-07 | E14 | 透传字段进 Redis | `vendorTemplateReplacement.cfg` 写 `PassThrough`、`KeywordId`，`RELOAD_VENDOR_REPLACE` | `config:file:vendorTemplate:{版本}` 里有这些字段 | ConfigFileIT |
| GE-08 | E15 | 关键字进 Redis | 改 `contentTemplate.cfg` 的 `[MKT]`，`RELOAD_CONTENT_TEMPLATE` | `contentTemplate.version` 变了，对应行是新正则 | ConfigFileIT |
| GE-09 | E14 | 文件写错时保留旧的 | `vendorTemplateReplacement.cfg` 改成读不了（权限）后 reload | `vendorTemplate.result=failed`，版本不变，规则仍按旧的处理 | ConfigFileIT |
| GE-10 | E13 | `senderReplacement.cfg` 读不了时同样处理 | 删掉文件后 `RELOAD_PHONE_PREFIX`；再放回（多一块）后 reload | 删掉时版本不变、在用规则保留、`phonePrefix.result=failed`；放回后重新读、`ok`，两块都在 Redis | ConfigFileIT |

### 3.2 测试环境

| 编号 | 检查 | 方法 | 预期 |
|---|---|---|---|
| GM-01 | 各模块配置一致 | 两台 `a2pGmmsConfig.sh check`；`HGETALL config:effective:{模块}:{N}` 比较各模块 | 除 ServerIP、NodeID 外一致；新项的值和文件相同 |
| GM-02 | 热加载项现场生效 | 运行中改 `StreamWriteBatchDefault` 0 → 1，`RELOAD_GMMS_CONFIG` | 1 分钟内 submit 主库 evalsha / 写入条数的比例下降；改回 0 后恢复 |
| GM-03 | 重启项 | 改 `Redis_RetrieveRedisInterval` 后 reload，再重启 | reload 后 `_meta.pendingRestart` 有它；重启后清空，30 分钟后 `drl:wdq:*` 开始出现 |
| GM-04 | 结果线程 | `CoreResult.WorkerMaxPoolSize` 30 → 60，reload | `jstack` 里 CoreResult 线程增多；压测时结果积压不增长 |
| GM-05 | 通道不回 DR | 测试通道配 `ChlIsSupportDeliveryReport: No`，`customer -a`，发一条 | 模拟器收到 `registered_delivery=0`；客户收到 DELIVERED；没有 `drl:` 键 |
| GM-06 | WDQ 标记 | 发一条通道不回 DR 的 MT，等 30 分钟 | `drl:wdq:{outMsgId}` 出现，TTL 约 48 h + 剩余有效期；过期 DR 发出后（直接删行的情况）标记消失 |

## 4. 待补用例放哪里

| 用例 | 套件 |
|---|---|
| RX-01～RX-04 | ReplacementIT（SP 组后面）；RX-01 也可以写成不启动 Core 的单元检查 |
| RX-05、RX-06、RX-12 | ReplacementIT（SR、VP 组） |
| RX-07～RX-10 | ReplacementIT（VP 组） |
| RX-11 | ClientHttpIT（通道处理对 HTTP 通道同样执行） |
| GE-01～GE-04 | GmmsReloadIT |
| GE-05～GE-10 | ConfigFileIT |

回归都在 A 的回归目录跑（`regression/run.sh ReplacementIT GmmsReloadIT ConfigFileIT`），等测试服务器可以用后再跑。

## 5. 用例代码和结果（2026-12-08，A 上回归环境）

| 套件 | 加的检查 | 结果 |
|---|---|---|
| ReplacementIT | RX-01～RX-12（VP 组后面的 RX 组）；新增 HTTP 通道 V908、客户 R909 | 197 项全部通过 |
| GmmsReloadIT | GE-01、GE-01b、GE-01c、GE-02、GE-03、GE-04 | 29 项全部通过 |
| ConfigFileIT | GE-05a/b、GE-06、GE-06b、GE-07、GE-08、GE-09a/b、GE-10a～c | 26 项全部通过（GE-09b、GE-10b 修复代码后）；ReplacementIT 另加 SR-12w（WARN），198 项全部通过 |

- 第一次跑时 RX-11、GE-08 失败，都是测试的问题，已改：
  - RX-11：HTTP 通道的 MT 写在 `stream:http:submit:{rssid}:*`，不在 `mt:routed`；池那部分的内容原来不带验证码，被通道模板规则回了 10503。日志里 HTTP 通道的池替换（`sender S1 -> H2`）和透传（`[VENDOR-TPL] ... pass-through`）都正常。
  - GE-08：内容模板一次加载 `contentTemplate.cfg`、`portalContentTemplate.cfg`、`templateId.cfg` 三个文件，回归环境只有第一个，加载报错、Redis 没写。测试里临时建两个空文件（服务器上三个文件都有）。
- **GE-09b 测出的代码缺口，已修复**：`A2PCustomerManager.loadVendorTemplateReplacement` 在文件读不了时只打 WARN 就返回，没有记失败，Redis 里仍是上一次的 `ok`；现在返回前调 `ConfigFilePublisher.publishFailure("vendorTemplate")`，记 `vendorTemplate.result=failed`，在用的规则和版本不变（GE-09a）。
- **`senderReplacement.cfg` 读不了（2026-12-08 修复，GE-10、SR-12w）**：原来文件不存在或读不了时，`comparePhonePrefixConfBlocks` 拿到 null 抛 NullPointerException，被 `loadPhonePrefix` 吞掉直接返回 1：在用规则是保留的，但没有日志、Redis 仍记 `ok`，而且文件的修改时间已记下，文件放回后修改时间相同时不会重新读。现在打 WARN（`... not loaded, the sender replacement rules in use are kept`），记 `phonePrefix.result=failed`，修改时间清掉，下次 reload 一定重新读。

### 全量回归（2026-12-08，A 上回归环境，`98ccc60`）

| 套件 | 通过 | 失败 | 已知缺陷 | 已知缺陷里通过的 |
|---|---|---|---|---|
| 103 个全部 OK | 2810 | 0 | 25（`known-defects.txt`） | 1（P-02 enquire_link before bind -> ESME_RINVBNDSTS） |

比 2026-12-01 全量（2656 项）多出的 154 项是 12-03～12-08 新加的用例；其他套件结果和以前相同。
