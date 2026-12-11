# DR 结果监控设计（给客户的 DR、通道回的 DR：成功 / 失败 / 没有）

> 日期：2026-12-11。状态：**已实现**（第 9 节，和设计不同的地方在 9.1）；第 8 节的四点已确认（2026-12-11）。
> 需求：在网关监控页面增加两组统计：
> 1. **给客户的 DR**（CDR 的 `IN_DELI_REP`）：成功多少、失败多少、没有（客户没收到 DR）多少；
> 2. **通道回的 DR**（CDR 的 `OUT_DELI_REP`）：成功多少、失败多少、没有（通道没回 DR）多少。

## 0. 先说清楚叫法

“indr / outdr”在网关里有两套相反的叫法，本文一律用中文，避免混淆：

| 本文 | CDR 类型 | 需求里的叫法 | 网关指标里的阶段名（`MetricsNames`） | 按谁统计 |
| --- | --- | --- | --- | --- |
| **给客户的 DR** | `IN_DELI_REP` | indr | `outdr`（发给客户的 DR） | 客户 ossid |
| **通道回的 DR** | `OUT_DELI_REP` | outdr | `indr`（供应商回来的 DR） | 通道 rssid |

新指标的名字沿用网关现有的阶段名（第 3 节），页面上只写中文。

## 1. 现状

| 项 | 现在有什么 | 缺什么 |
| --- | --- | --- |
| 网关性能监控页、客户/通道监控页（指标） | 通道视角“通道DR回收”：收到 DR、Core 处理、回收比（收到 DR ÷ 发给供应商）；客户视角“客户DR下发”：生成 DR、发给客户、发送失败 | **不分成功、失败**；没有“没回”的数；客户收到的 DR 是什么状态看不到 |
| “DR / Submit 成功率（监控消息图表）” | 另一条链路：只对配置了 `SmsOptionWrMonitorCDR` 的客户、通道，Core 把 CDR 摘要推到 Redis `CDR` 列表，另外的程序统计 | 只覆盖打开了这个选项的客户、通道；和网关监控页是两套 |
| 网关对“没回 DR”的处理 | 等 DR 的记录（WDQ）到期（cm.cfg `ExpireTime`）后，MQM 取出（`MessageStoreManager.getExpiredMessage`），**网关自己给客户生成一条 DR**：客户支持过期 DR（`SmsOptionIsSupportExpiredDR`）回 `EXPIRED`，**不支持的回 `DELIVERED`** | 这条 DR 写成 `IN_DELI_REP` 后和真实的 DR 分不开；客户看到的“成功”里混着“通道其实没回”的 |

所以要回答的三个数里，“没有”最关键，也最容易算错：

- **通道没回**：到期前一直没等到通道的 DR。只有到期（`ExpireTime`，通常是一两天）才能确定，确定的时间比发送晚很多。
- **客户没收到**：客户要了 DR 但最终没送到（客户一直没连上、送达失败放弃），或者客户根本没要 DR（`registered_delivery=0`）。由于到期补发，**要了 DR 的客户最终几乎都会收到一条 DR**，其中“过期补发”的那部分需要单独看。

## 2. 统计口径

### 2.1 成功、失败

| 状态 | 算作 |
| --- | --- |
| `10000` DELIVERED | 成功 |
| 其他最终状态：`102xx` EXPIRED、`103xx` DELETED、`104xx` UNDELIV、`105xx` / `107xx` / `108xx` REJECTD、`109xx` UNKNOWN 等 | 失败（再按这几类细分，第 3 节） |
| 中间状态：`10001` ACCEPTD、`10105` ENROUTE | 不计（不是最终结果） |

按 **DR 的条数**计（和 CDR 一样）：长短信每段一条 DR，就按段计；分母（“应回”）也按段计，口径在实现时用 CDR 实测核对（第 6 节）。

### 2.2 “没有”

| 组 | “没有”分成 | 什么时候计 |
| --- | --- | --- |
| 通道回的 DR | **通道没回（到期）**：外发成功、要 DR，到期也没等到通道的 DR | 到期时（MQM 取出过期的 WDQ 记录、生成 DR 的时候），**按通道** |
| 给客户的 DR | **过期补发**：上一行的情况网关给客户生成的 DR（其中 EXPIRED 多少、DELIVERED 多少）。客户收到了，但不是通道的结果 | 到期生成这条 DR 时，**按客户** |
| | **送达客户失败**：DR 发给客户最终放弃（重发到期） | 放弃时，按客户 |
| | **没要 DR**：客户提交时 `registered_delivery=0` | 收到 MT 时（`IN_SUBMIT`），按客户 |
| 两组都有 | **还在等**：应回 − 成功 − 失败 − 没有 | 不单独计，页面上算出来（只对长时间段有意义，2.3） |

### 2.3 时间的口径（重要）

指标按**事件发生的时间**计：DR 到了算在 DR 到的那一分钟，“通道没回”算在到期的那一分钟，“应回”算在外发成功的那一分钟。所以：

- 看**一小时、几小时**：成功、失败比较准；“没回”“还在等”不准（这一小时发的消息还没到期，算的是一两天前发的消息的到期）。
- 看**一天、一周**：前后的错位基本抵消，比较准。
- 要**按发送时间精确统计**（“12-10 发的消息，最终多少成功、失败、没回”），用第 5 节的 CDR 日报。

页面上要写明这一点（同现在“通道DR回收比”的说明）。

## 3. 网关：新增的计数

### 3.1 在哪里计

| 计数 | 位置 | 说明 |
| --- | --- | --- |
| 成功、失败（两组）；应回（两组）；没要 DR | **`CDRManager.add(CDR)`**：所有 CDR 都经过这里，前面有一次去重（`StreamAttempt.once`），同一条 CDR 只计一次。`IN_DELI_REP` → 给客户的 DR；`OUT_DELI_REP` → 通道回的 DR；`OUT_SUBMIT` 成功且要 DR → 通道应回；`IN_SUBMIT` 要 DR → 客户应回，不要 → 没要 DR | 和 CDR 完全一致，和以后按 CDR 核对的结果对得上。`add4StoreDR` 那条路径同样计 |
| 通道没回（到期）、过期补发 | **`MessageStoreManager.getExpiredMessage`** 生成 DR 的地方（WDQ 到期的那一段）：按通道计“没回”，同时在这条 DR 上打一个新标志位（`MilterActionCode` 第 17 位，`EXPIRY_BIT`；1～16 位已经用了） | 这条 DR 后面写 `IN_DELI_REP` 时，`add` 看到这个标志，**算作“过期补发”，不算进成功、失败**，也不算通道的 DR。开销：到期时设一个位（这条消息本来就在处理）、写 CDR 时判断一个位，没有额外的 Redis、数据库操作 |
| 送达客户失败 | 给客户的 DR 重发到期、放弃的地方（RDQ 到期处理；实现时确认具体位置） | 按客户 |

**假 DR**：`IN_DELI_REP` 带假 DR 标志（第 15 位 `GIVEN_BIT`）的，成功、失败照常计，另外计一份“其中假 DR”，页面上可以看出客户的成功率里有多少是假 DR 给的。通道回的真实 DR 照常算在通道那一组（假 DR 不影响通道的成功率）。

### 3.2 名字

系统合计（`[METRICS-TPS]`，一直开着）：

| 名字（省略 `{m}.`） | 含义 |
| --- | --- |
| `business.core.outdr.expected` | 给客户的 DR 应回：客户提交、要 DR |
| `business.core.outdr.no_request` | 客户没要 DR |
| `business.core.outdr.success` / `fail` | 给客户的 DR 成功 / 失败（不含过期补发） |
| `business.core.outdr.fail_expired` / `fail_undeliv` / `fail_rejected` / `fail_other` | 失败按类（`fail` 是它们之和） |
| `business.core.outdr.fake_success` / `fake_fail` | 其中假 DR 的 |
| `business.core.outdr.expiry_expired` / `expiry_delivered` | 过期补发：EXPIRED / DELIVERED |
| `business.core.outdr.give_up` | 送达客户失败 |
| `business.core.indr.expected` | 通道应回：外发成功、要 DR |
| `business.core.indr.success` / `fail` | 通道回的 DR 成功 / 失败 |
| `business.core.indr.fail_expired` / `fail_undeliv` / `fail_rejected` / `fail_other` | 失败按类 |
| `business.core.indr.none` | 通道没回（到期） |

按客户 / 通道（`[METRICS-SSID]`）：同样的动作名，`ssid.{ssid}.outdr.{动作}`（客户）、`ssid.{ssid}.indr.{动作}`（通道）。按类的失败、假 DR 只在系统合计里有，按 ssid 只有 `expected`、`success`、`fail`、`none` / `expiry_*` / `give_up` / `no_request`，控制数量。

**按 ssid 的这几项由新开关 `Metrics.DrResult.Ssid.Enable`（默认 `true`）控制，不依赖 `Metrics.Ssid.Enable`**（线上不开 `Metrics.Ssid.Enable` 也能看到按客户、通道的 DR 结果；开销见 3.3）。实现时：加进 `GmmsUtility` 的热加载白名单（同 `Metrics.Ssid.Enable`，`RELOAD_GMMS_CONFIG` 生效），同步更新《配置项说明》（作用、默认值、所在文件、生效方式）。

都是 Core 在计（CDR 由 Core 写；MQM 到期的 DR 也交给 Core 处理），用现有的 `MetricsCollector` 计数器。

### 3.3 开销（按 ssid 默认打开的依据）

| 方面 | 估计 | 结论 |
| --- | --- | --- |
| Redis | **不访问 Redis**：计数在内存（`MetricsCollector` 的 `LongAdder`）；每个窗口的 Redis 快照（`metrics:{模块}:{NodeID}`）本来就**不含按 ssid 的**（《性能监控指标说明》6.3） | 没有影响 |
| 网关 CPU | 每条 CDR 多 1～2 次计数：拼一个名字、查一次 `ConcurrentHashMap`、加一，共约 0.3～0.5 微秒。一条 MT 一般 4 条 CDR，按 5000 条/秒算，每秒多约 5～10 毫秒 CPU（一个核的 0.5%～1%），和现有计数同一量级（《性能监控指标说明》8.4：整体 1% 以内） | 可以忽略 |
| 网关内存 | 每个（ssid，动作）一个计数器：活跃的客户 + 通道约 100～300 个 × 4～6 个动作 = 几百到两千个，几百 KB | 可以忽略 |
| metrics 日志 | 只输出这个窗口里不为 0 的计数：100 个活跃的 ssid × 5 项 ≈ 500 项，一个窗口（30 秒）约 20 KB，每个 Core 一天约 60 MB，在 metrics 日志的滚动、保留（7 天）之内 | 日志量增加，可以接受 |
| 采集程序、Portal | 每批多几十 KB（gzip 后约 1/5）；`gw_ssid_5m` 每天多约 15 万行（保留 15 天，约 200 万行），`gw_ssid_1h`、`gw_ssid_1d` 少得多 | 可以接受 |

结论：**不影响网关和 Redis 的性能**，按 ssid 单独开、默认打开。客户、通道非常多（几千个活跃）时，日志和 Portal 的行数按比例增加，必要时把开关关掉（热加载，不用重启）。

## 4. Portal：页面

采集程序（gw-metrics-agent）原样转发所有指标，不用改。Portal 要改：指标目录（`GatewayMetricCatalog`）认识新名字，图（`GatewayMetricPanels`）加下面这些；存储、汇总用现有的按分钟的计数表，按 ssid 的最细 5 分钟。

### 4.1 网关性能监控页（“业务流量”区，加两张图）

| 图 | 曲线（左轴 条 或 条/分钟） | 右轴 % |
| --- | --- | --- |
| **给客户的 DR 结果** | 成功、失败、过期补发、送达客户失败、没要 DR；应回（虚线） | 成功率 = 成功 ÷（成功 + 失败）；补发占比 = 过期补发 ÷（成功 + 失败 + 过期补发） |
| **通道回的 DR 结果** | 成功、失败、没回（到期）；应回（虚线） | 成功率 = 成功 ÷（成功 + 失败）；回收率 =（成功 + 失败）÷ 应回 |

悬停时失败可以展开成 EXPIRED / UNDELIV / REJECTD / 其他；“其中假 DR”在给客户那张图的悬停里列出。

### 4.2 客户 / 通道监控页

- 客户视角加一张“**客户DR结果**”（4.1 第一张，按这个客户）；通道视角把“通道DR回收”换成“**通道DR结果**”（4.1 第二张，按这个通道，原来的回收比保留为右轴的回收率）。
- 两个视角各加一个**表格**“DR 结果（所选时间）”：每行一个客户 / 通道，列：应回、成功、失败、没有（客户：过期补发 + 送达失败；通道：没回）、成功率、回收率；可以按任一列排序，默认按“没有”从多到少。点一行切换到这个客户 / 通道的明细（同现在的排行）。这就是“成功多少、失败多少、没有多少”最直接的回答。

### 4.3 计算

- 比例都用所选时间内**各计数的和**再除（不是把每分钟的比例平均）。
- “还在等”=应回 − 成功 − 失败 − 没有，小于 0 时显示 0；只在表格里显示，并提示 2.3 的时间口径。
- 没有分母时比例不画（同现有规则）。

## 5. 按发送时间的精确统计（可选，第二步）

指标是按事件时间的（2.3）。要回答“某一天发出的消息最终结果”，用 CDR 按消息串起来最准，已经有现成的做法：CDR 回放第 1 阶段的 `CdrProfile`（按 MsgID 把一条消息的 CDR 串起来，`tools/cdr-replay`）。

做法：每天定时（到期时间之后，比如发送日之后第 3 天）对“发送日”的 CDR 跑一次，按客户、按通道输出：发出、通道成功 / 失败 / 没回、客户成功 / 失败 / 过期补发 / 没收到。可以作为 `CdrProfile` 的一个新报告，也可以导入 Portal 作为“DR 结果日报”。这一步不影响网关代码，和指标互相核对。

## 6. 实现时要确认的

| 项 | 怎么确认 |
| --- | --- |
| 长短信的计数口径 | 用 CDR 实测：客户分段发 / 一条发、通道拆段时，`IN_SUBMIT`、`IN_SUBMIT_PARTIAL`、`OUT_SUBMIT`、`IN_DELI_REP`、`OUT_DELI_REP` 各有几条，定“应回”按什么计，使应回和成功 + 失败对得上 |
| 过期补发的路径 | 除了 WDQ 到期（`getExpiredMessage`），Redis 里等 DR 的记录到期（`RetrieveRedisDRThread`）、长短信到期（`CsmExpirySweeper`，它生成 EXPIRED / UNDELIVERABLE）是否也要计“没回 / 过期补发” |
| 送达客户失败的位置 | 给客户的 DR 重发（RDQ）到期放弃的代码位置 |
| 过期补发的 DR 是否也写 `OUT_DELI_REP` | 如果写，`add` 里按 `EXPIRY_BIT` 排除，不算通道的 DR |
| 假 DR 方式 3（改写真实 DR） | 改写后给客户的是 DELIVERED、`OUT_DELI_REP` 是真实状态：两组各按自己的 CDR 计，正好分开 |

## 7. 改动范围（估计）

| 部分 | 改动 |
| --- | --- |
| 网关 | `CDRManager.add` / `add4StoreDR` 里按类型、状态计数（约 60 行）；`getExpiredMessage` 计“没回”、打 `EXPIRY_BIT`；RDQ 放弃处计数；`MetricsNames` 加名字；单元测试、`FakeDrIT` / `CoreDrBizIT` 里加检查（成功、失败、过期补发、假 DR 各计在哪） |
| 采集程序 | 不改 |
| Portal | 指标目录、两张系统图、客户 / 通道各一张图和一个表格；`网关监控图使用说明` 加这几张图的说明 |
| 文档 | `性能监控指标说明` 加新指标；本文改成实现说明 |
| 配置 | 新增 `Metrics.DrResult.Ssid.Enable`（GmmsConfig，默认 `true`，热加载白名单）；更新《配置项说明》 |

性能：每条 CDR 多一两次内存计数，和现有的计数一样，可以忽略。

## 8. 确认的决定（2026-12-11）

| # | 问题 | 决定 |
| --- | --- | --- |
| 1 | 过期补发的 DR（客户不支持过期 DR 时是 DELIVERED）是否单独算 | 原则：如果单独算既复杂又影响性能就不单独算。评估：**不影响性能**（到期时设一个标志位、写 CDR 时判断一个位，没有额外的 Redis、数据库操作，3.1）；复杂度小（一个标志位、一处计数，要核对的到期路径列在第 6 节）。所以**单独算**（“过期补发”），不进成功率 |
| 2 | 假 DR 给的成功是否算进客户的成功率 | **算**，另外列“其中假 DR” |
| 3 | 按客户、通道的 DR 结果是否单独一个默认打开的开关 | 原则：影响网关或 Redis 性能就不单独列出来。评估（3.3）：**不访问 Redis，网关 CPU、内存可以忽略**，只增加 metrics 日志和 Portal 的行数。所以**单独处理**：新开关 `Metrics.DrResult.Ssid.Enable`，默认 `true`，热加载 |
| 4 | 按发送时间的 CDR 日报（第 5 节） | **第二步再做**；先做指标和页面 |

## 9. 实现说明（2026-12-11）

### 9.1 和上面的设计不同的地方

| 项 | 设计 | 实现 | 原因 |
| --- | --- | --- | --- |
| 过期补发的标志 | `MilterActionCode` 第 17 位 | **第 13 位**（`DrResultMetrics.EXPIRY_BIT`） | `milterActionCode` 只有 2 个字节（`MessageBase` 的 `byte[2]`，`int2bytes` 也只保留 2 个字节），第 17 位存不下；第 13 位是旧的假 DR 标志，2026-11-10 假 DR 重新设计后不再使用（代码里已经没有读写它的地方），升级前在途的消息早已过期清理。CDR 的 `MilterActionCode` 列在过期补发的 DR 上会有 4096 |
| “其中假 DR” | 看 `IN_DELI_REP` 上的假 DR 标志（第 15 位） | **决定回假 DR 时计**（`FakeDr.send` → `DrResultMetrics.onFake`） | 假 DR 本身故意不带标志（`FakeDr.build` 清掉 `GIVEN_BIT`：带着它的 DR 不会再发给客户） |
| 通道没回 | 到期时计 `none` | 到期时计 `none`，**之后通道的 DR 又来了计 `late`**；**一直没回 = `none` − `late`** | 最常见的情况是客户的过期时间早于通道的最终过期时间：WDQ 的行改成 Retrieved 留着，通道的 DR 以后还可能来（`WdqExpiryIT` WQ-08）。到期时不计会漏掉大部分；计了又不扣会重复 |
| 给客户的 DR 状态 11005 | — | **不计**（不是成功也不是失败） | `IN_DELI_REP` 是 Server 回报发送结果后写的；发给客户失败时状态是 11005（`FAIL_SENDOUT_DELIVERYREPORT`），DR 进 RDQ 重发，下次成功还会再写一条 `IN_DELI_REP` |
| 送达客户失败 | 一处 | 两处：`handleInDeliveryReportRes`、`handleMessageError` 里重试用完（`isLastRetry`）放弃 RDQ 的地方 | 两条路径都会放弃给客户的 DR |
| 过期补发按状态 | EXPIRED、DELIVERED | 再加 `expiry_undeliv` | 到期的记录原来是发送失败的（2500 等），客户不支持过期 DR 时网关回 UNDELIVERABLE |

### 9.2 改动

| 部分 | 文件 |
| --- | --- |
| 网关 | 新增 `metrics/DrResultMetrics.java`；`CDRManager.add`、`add4StoreDR` 调 `onCdr`；`MessageStoreManager.getExpiredMessage` 调 `onExpiry`（拆段后的每段都打标志；WDQ 里外发成功、还在等 DR 的计 `none`），`handleOutDeliveryReportReq` 的 Retrieved 分支调 `onLate`，两处 RDQ 放弃调 `onGiveUp`；`FakeDr.send` 调 `onFake`；`GmmsUtility` 读 `Metrics.DrResult.Ssid.Enable`、加进热加载白名单 |
| Portal | `GatewayMetricPanels`：系统图 `drCustomer`、`drChannel`，客户、通道图 `drResult`；`GwMetricQueryMapper.selectSsidTotals`；`GatewayMetricsQueryServiceImpl.drTable` / `drRows`，接口 `GET /admin/chart/gwSsid/drTable?view=&period=`；页面 `monitor-chart-gateway.html`（业务流量区两张图，选客户时换成客户的）、`monitor-chart-gateway-ssid.html`（两个视角各一张图、DR 结果表格）及其 JS、CSS |
| 采集程序 | 不改（原样转发所有指标；`business.*` 和按 ssid 的 Portal 本来就收） |
| 文档 | 《性能监控指标说明》3.1“DR 结果”、《配置项说明》`Metrics.DrResult.Ssid.Enable`、Portal《网关监控图使用说明》2.3a、3.1、3.2、3.3 |

### 9.3 没有覆盖的

| 情况 | 说明 |
| --- | --- |
| 过了最终过期时间（`MessageFinalExpireTime`）还没生成 DR 的 WDQ 记录 | 网关不给客户 DR，清理任务直接删掉（MQM 长时间停着才会有），这种不计 |
| RDQ 超过 `ClearTime` 被清理任务批量删掉的 | 按时间批量 DELETE，不读出来，不计（正常的放弃走 9.1 的两处） |
| 长短信拼不齐到期（`CsmExpirySweeper`）给客户的 EXPIRED / UNDELIVERABLE | 消息没有外发过，按普通的给客户的失败 DR 计（它写 `IN_DELI_REP`），不算过期补发 |
| 第 5 节按发送时间的 CDR 日报 | 第二步再做（第 8 节第 4 点） |

### 9.4 测试

| 测试 | 结果 |
| --- | --- |
| 单元 `DrResultMetricsCheck`（`suites.txt`，新）15 项 | 全部通过：应回（短消息 1 条、分段的按段、IN_SUBMIT 不重复计）、没要 DR；成功、失败、按类；11005 / ENROUTE / ACCEPTD 不计；通道应回（只算外发成功、要 DR、通道不为 0）；过期补发打第 13 位、计 `none`、写 CDR 时算 `expiry_*` 不进成功失败、它的 `OUT_DELI_REP` 不算通道的；`late`、`give_up`、假 DR 只计系统；开关关掉只计系统合计；第 13 位经过 Stream 的序列化还在（值 4096） |
| `WdqExpiryIT`（手动套件，真实 MySQL，A 上）加 3 项 | 26 项全部通过：到期生成的 DR 带第 13 位（WQ-21）；通道 8 计 `none` + 2（WQ-22）；通道的 DR 到期后才来计 `late` + 1（WQ-23） |
| `FakeDrIT`、`CoreDrBizIT`、`CsmCdrIT` | 39、41、24 项通过（DR、CDR 的行为没有变） |
| Portal `mvn package`（JDK 8，A 上） | 37 个单元测试全部通过，新增 `GatewayMetricsQueryTest.drResultPanelsAndTable`：两张系统图的成功率、补发占比、回收率，通道图的比例，表格的“没回 = none − late”、客户的“没有 = 补发 + 放弃”、排序、补发不进成功率 |
| 全量回归（A，105 个套件） | 通过 2892、失败 0、已知 25、FIXED 1，没有失败的套件。`DrResultMetricsCheck` 15、`ReplayChainIT` 16、`GwMetricsAgent` 29 项（这次把 `tools/` 也拷了过去，能跑了）都通过。FIXED 是 `ServerFuncIT` 的 P-02（时序竞争、有时会通过，和这次改动无关） |

没有部署到测试机：网关换 jar、Portal 测试环境重新部署后，在“网关性能监控”“客户/通道监控”上就能看到（过期补发、到期未回要一两天后才有数）。
