# 近期配置功能测试（写入合并、按批写出、早到 DR、WDQ 标记、Redis 布局）

> 日期：2026-12-07。范围：2026-12-03～12-05 新增或修改、以及查过行为的配置功能（提交 `d9ab8d2`、`9998071`、`03716ff`、`67fd766`，测试环境的 Redis 布局和配置调整）。配置项的完整说明见《配置项说明》，设计见《减少每条消息Redis命令数设计》《DR早到重试与outbox应答超时改进设计》7、《两台机器全新部署手册》15。
>
> 用例分三类：**已有**（回归里有这项检查，写出套件和检查号；2026-12-07 补的标“12-07 补”）、**手动套件**（WdqExpiryIT，要真实 MySQL，设好 `WDQ_DB_*` 后 `run.sh WdqExpiryIT`）、**测试环境**（两台机器或压测，按步骤手工做）。

## 1. 功能清单

| # | 功能 | 配置项 | 文件 | 默认 / 测试环境的值 | 生效方式 | 来源 |
|---|---|---|---|---|---|---|
| F1 | 写 stream 合并（Server 写 MT、DR 结果，Client 写外发结果、通道 DR） | `StreamWriteBatchDefault`、`StreamWriteBatchMaxWaitMs`、`StreamWriteBatchMax`、`StreamWriteBatchInFlight` | GmmsConfig | 0 / 5 / 64 / 2 | 热加载 | 新增 |
| F1 | 同上，按客户、通道 | `StreamWriteBatch`、`StreamWriteBatchMaxWaitMs` | cm.cfg | -1（用全局） | `RELOAD_CUSTOMER` | 新增 |
| F2 | Core 按批写 `mt:routed`（标记副本） | `CoreRoutedBatchProduce` | GmmsConfig | true | 热加载 | 新增 |
| F3 | Core 按批认领 outbox | `CoreOutboxBatchClaim` | GmmsConfig | true | 热加载 | 新增 |
| F4 | 写 stream 少写 `idx:streams`、认领少命令、outbox 认领少 EXISTS、DR 匹配删除不再 ZREM 旧集合 | 无 | — | — | — | 行为改动 |
| F5 | 早到 DR 的到期从 Core 第一次查找算起 | `EarlyDr.Enable`（已有）；T = 通道的 `SMPPSubmitPendingRedisTimeoutSeconds`，没配用 `BufferTimeout` | GmmsConfig、cm | true；T 默认 60 秒 | 热加载 / `RELOAD_CUSTOMER` | 行为改动 |
| F6 | WDQ 标记：Core 只对有标记的 DR 查 WDQ；MQM 只查 Redis，随 DR 写回原消息 | 无（标记过期用模块属性 `DRClearTime`，默认 48 小时） | — | — | — | 行为改动 |
| F7 | MQM 过期消息每次查询行数 | `MQM.ExpiredMessageBatchSize` | GmmsConfig | 500（原来写死 WDQ 50、其他 100） | 热加载 | 新增 |
| F8 | DR 匹配数据放多久搬进 WDQ | `Redis_RetrieveRedisInterval` | GmmsConfig | 代码默认 30；测试环境 1000 → **30** | 重启 | 测试环境改值 |
| F9 | Core 处理外发结果的线程数 | `RedisStreamConsumer.CoreResult.WorkerCorePoolSize` / `WorkerMaxPoolSize` | GmmsConfig | 代码默认 10 / 30；测试环境 30/30 → **60/60** | 热加载 | 测试环境改值 |
| F10 | Redis 布局：state 主在 B，submit、report 没有从库，各 4 个主库 | `Redis_master_*`、`Redis_slave_*`、`Redis_submit_masters/slaves`、`Redis_report_masters/slaves` | GmmsConfig | 见《两台机器全新部署手册》15 | 重启（改主库列表前队列要空） | 测试环境改布局 |
| F11 | 通道不回 DR | `ChlIsSupportDeliveryReport: No` | cm | Yes | `RELOAD_CUSTOMER` | 查过行为 |
| F12 | 模块注册表、不停机增减模块 | `ModuleRegistryEnable`；`bin/a2pctl.sh` | GmmsConfig；脚本 | false | 重启 | 查过行为、新增脚本 |
| F13 | 压测期间的日志级别 | 用例 `conf.sed/log4j2.xml`（`com.king` 改 info） | routetest 用例 | 跑完放回 trace | `run_case.sh` | 修复 |
| F14 | 压测消息核对 | `regression/routetest/bin/perf_count.sh` | 脚本 | — | — | 新增 |

## 2. 用例

### 2.1 F1 写 stream 合并

| 编号 | 场景 | 步骤 | 期望 | 现状 |
|---|---|---|---|---|
| WB-01 | 哪些 stream 参加 | 对 `mt:pending`、`core:results:{ssid}:{分片}`、`core:inbound-dr`、`dr:pending` 等取 ssid | 前三种取出 ssid，其他 -1 | 已有 StreamWriteBatchIT SWB-01 |
| WB-02 | 默认不合并 | 不配 cm、不配全局 | `enabledFor` 为 false，一条写入一次 Lua | 已有 SWB-02、SWB-10 |
| WB-03 | 全局打开、客户排除 | `StreamWriteBatchDefault=1`，客户配 `StreamWriteBatch:0` | 全局生效，该客户不参加 | 已有 SWB-03、SWB-04 |
| WB-04 | 全局关闭、客户打开 | 全局 0，客户配 1 | 该客户参加 | 已有 SWB-05 |
| WB-05 | 并发合并 | 200 个线程同时写同一主库，`InFlight=1` | 每条都有自己的 id、都写进 stream，Lua 次数远少于 200 | 已有 SWB-06、SWB-07（实测 6 次） |
| WB-06 | 一项失败不影响同批 | 一批里一个 key 是字符串 | 这一项失败，同批另一项写入 | 已有 SWB-08 |
| WB-07 | DR 结果和确认在一批里 | 打开合并，Server 写客户 DR 的结果 | 结果写入，`dr:pending` 那条被确认并删除 | 已有 SWB-09 |
| WB-08 | 等待超时单独写 | `InFlight=1`，在途的批不回来（测试里把 lane 的 `inFlight` 置 1），GmmsConfig `MaxWaitMs=300`；再给客户配 `StreamWriteBatchMaxWaitMs:50` | 排队 300 ms 后自己单独写、成功；客户配置优先，50 ms 就单独写 | 已有 SWB-12、SWB-13（12-07 补） |
| WB-09 | 热加载 | 运行中改 `StreamWriteBatchDefault` 0→1→0、改客户的 `StreamWriteBatch` | 下一条消息按新值走，不用重启 | 已有 SWB-03～SWB-05、SWB-10（每次写入时读配置）；`RELOAD_GMMS_CONFIG` 命令本身靠 GmmsUtility 白名单，**测试环境**确认 |
| WB-10 | 每批上限 | `StreamWriteBatchMax=4`，并发 100 条 | 全部写入，Lua 至少 25 次（每次最多 4 条） | 已有 SWB-11（12-07 补） |
| WB-11 | 整批 Lua 失败 | 打开合并，门铃集合换成字符串（整批出错） | 写入返回失败（Server 据此给客户回 submit_sm_resp 失败） | 已有 SWB-14（12-07 补；Server 回错误码那一步见 Server 套件原有用例） |
| WB-12 | 打开合并后的端到端 | `SUITE_JAVA_OPTS="-Dit.props=StreamWriteBatchDefault=1"` 跑 Server、Client、Core 的 13 个套件 | 全部通过 | 已做（2026-12-04，488 项） |

### 2.2 F2 Core 按批写 `mt:routed`

| 编号 | 场景 | 步骤 | 期望 | 现状 |
|---|---|---|---|---|
| RB-01 | 默认打开 | 读 `CoreRoutedBatchProduce` | true | 已有 RoutedBatchIT RB-00 |
| RB-02 | 处理中不写、批尾一次写 | 一批 MT 处理，检查 `mt:routed`，再 flush | 处理中 0 条；flush 后全部写入，每个 stream 批、每个主库一次 Lua；outbox 一起写 | 已有 RB-01～RB-05 |
| RB-03 | 写完确认前崩溃，单条重投 | flush 后不确认，等租约过期，逐条按自动认领重投 | 不重复外发，重投的条目都确认 | 已有 RB-06、RB-07 |
| RB-04 | 3 个主库：标记副本 | `-Drb.masters=3` | 部分 MT 的防重字段写在副本 `core:mt:*:mt`，带过期；单条重投查副本，不重复 | 已有 RoutedBatch3IT RB-06、RB-08 |
| RB-05 | 没处理完的条目不写 | 一条处理中途放弃 | 它的 MT 不写，重投时写一次 | 已有 RB-09、RB-10 |
| RB-06 | 批量写失败 | 通道 8 的 `mt:routed` 都换成字符串（整批 Lua 出错） | 失败的条目从这批确认里去掉（`Batch.unfinish`），留在 pending；修好后重投只写一次并确认 | 已有 RB-14、RB-15（12-07 补，1 主库和 3 主库都跑） |
| RB-07 | 打开、关闭 | 起真实的 MT 消费者，打开时发一条；运行中改 `CoreRoutedBatchProduce=false` 再发一条 | 打开时 STREAM-PUT 带 `batch=`；关闭后单条写，没有 `batch=`；都只写一次 | 已有 RB-20、RB-21（12-07 补） |
| RB-08 | 确认后删副本 | 3 个主库，一批正常确认 | 这批的 `core:mt:*:mt` 副本被删 | 已有（MultiMaster3IT 结束时检查没有残留 `core:mt:*`） |
| RB-09 | 指标与日志 | 看 `redis.op.xadd` 计时、MT 日志顺序 | 按批写仍记 `xadd`；日志顺序 STREAM-GET → CDR → MT-ROUTE → MT-TO-CLIENT → STREAM-PUT → STREAM-ACK | 已有 MetricsIT MI-07d、LogChainCoreIT L-C1b |
| RB-10 | 杀 Core 时分片里仍有消息 | 发 3000 条，200 ms 时杀 Core 1，手动把分片给 Core 2 | 每条 MT 只发一次 | 已有 CoreFailoverIT FT-06k～n |

### 2.3 F3 按批认领 outbox

| 编号 | 场景 | 步骤 | 期望 | 现状 |
|---|---|---|---|---|
| OB-01 | 一批 submit 结果一次认领 | 3 条结果 `claimResults` | 全部 FIRST，outbox 和 meta 删除（每条 2 个 key） | 已有 RoutedBatchIT RB-11、RB-12 |
| OB-02 | 幂等、迟到结果 | 同一结果 id 再认领；换 id 认领 | 同 id FIRST，换 id STALE | 已有 RB-13 |
| OB-03 | 本主库找不到 | 结果没有 outbox | 批量认领不返回它（UNTRACKED），交给单条认领（会再试其他主库） | 已有 RB-16（12-07 补） |
| OB-03b | 消费者按批认领 | `ResultStreamConsumer.preclaim` 两条 submit 结果 | 一起认领 | 已有 RB-17（12-07 补） |
| OB-04 | 一批只有一条 | 一批里只有 1 条 submit 结果 | 不走批量，单条认领 | 已有 RB-18（12-07 补） |
| OB-05 | 关闭 | `CoreOutboxBatchClaim=false` | 不走批量 | 已有 RB-19（12-07 补） |

### 2.4 F4 少写的命令

| 编号 | 场景 | 步骤 | 期望 | 现状 |
|---|---|---|---|---|
| IX-01 | 新 stream 进集合 | 第一次写 | 门铃新加，`idx:streams` 有它 | 已有 BacklogDoorbellIT BD-10 |
| IX-02 | 门铃已在不再 SADD | 删掉集合成员后再写 | 写入成功，集合不变 | 已有 BD-11 |
| IX-03 | 全量校正 | stream 删掉、门铃留着，触发全量扫描 | 成员和残留门铃一起删；再写时重新进集合；存在的 stream 不受影响 | 已有 BD-12～BD-14 |
| IX-04 | 旧 `drl:due` 成员 | 删除 DR 匹配数据后看旧集合 | 旧集合成员留着，MQM 认领时找不到值、清掉 | 已有 DrLookupIT DL-10b、DL-10c |
| IX-05 | 认领脚本 | 第一次、重投、BUSY、DONE | 结果和改动前一致（5 条命令改 3 条） | 已有 AttemptBatchIT 全部 |

### 2.5 F5、F6 早到 DR 和 WDQ 标记

| 编号 | 场景 | 步骤 | 期望 | 现状 |
|---|---|---|---|---|
| ED-01 | 到期从 Core 查找算起 | Core 查不到原消息 | 到期 q+T/2，截止 q+T（q 是 Core 查找的时间） | 已有 EarlyDrIT ED-01、ED-02 |
| ED-02 | 写回带原消息 | MQM 第二次找到原消息 | 写回的 DR 带 `original` 字段；删掉 Redis 里的匹配数据后 Core 仍能匹配 | 已有 ED-03 |
| ED-03 | 收到后等了 T/2 才查 | DR 在入站流排队超过 T/2 | 仍有两次查找，都找不到才丢 | 已有 ED-04 |
| ED-04 | 排队超过 T | DR 收到后超过 T 才被 Core 处理 | 进早到队列（不再直接丢），不查 WDQ；结果处理后写回并匹配，客户收到一条 DR | 已有 ED-05 |
| ED-05 | 有标记：Core 查 WDQ | 原消息在 WDQ 且有 `drl:wdq:*` | Core 查一次 WDQ 匹配，不进早到队列；最终 DR 删标记、清 WDQ 行 | 已有 ED-08a、ED-08b |
| ED-06 | 有标记但 WDQ 里还没有 | 标记在、WDQ 查不到 | 收到不到 T：不确认、留给重投；超过 T：丢弃 | 已有 ED-08c |
| ED-07 | 没有标记不查 WDQ | 新 DR、超过 T 的 DR | 都进队列，WDQ 查询次数 0 | 已有 ED-11 |
| ED-08 | 删 WDQ 行时删标记 | `deleteWdqMarks` | 标记删除 | 已有 ED-08d（只测方法本身） |
| ED-09 | 写 WDQ 时写标记、过期时间 | `insertMessageToDB(msg, WDQ)` | `drl:wdq:{outMsgId}` 存在，TTL 超过 47 小时（到有效期 + `DRClearTime` 48 小时） | **手动套件** WdqExpiryIT WQ-15、WQ-17（12-07 补，12-08 通过） |
| ED-10 | MQM 过期删行删标记 | WDQ 一行到期、直接删除（DateIn 往前改 30 天，通道最终有效期早于客户有效期） | 过期 DR 发给客户，行和标记都删 | **手动套件** WQ-19（12-07 补，12-08 通过） |
| ED-11 | 保留行保留标记 | 通道最终有效期比客户长，行改成 12000 Retrieved | 标记保留；之后通道 DR 到达能找到原消息 | **手动套件** WQ-16、WQ-08a（12-07 补，12-08 通过） |
| ED-12 | 批量读标记 | 一批两条，一条有标记 | 标记和匹配数据在同一次 MGET 读到，没有单独的 GET | 已有 EarlyDrIT ED-12（12-07 补） |
| ED-13 | 写回的原消息读得回 | 带 `original` 写入站 DR 流，再读出 | `GmmsMessage.attachedOriginal` 是写进去的原消息 | 已有 ED-13（12-07 补）；进死信流后保留 `original` 仍**待补** |
| ED-14 | 关闭早到队列 | `EarlyDr.Enable=false` | 不进早到队列，按原来的方式处理（Core 自己查 WDQ，查不到存起来） | 已有 ED-10a/b、ED-10c（12-07 补：Core 自己查一次 WDQ） |

### 2.6 F7、F8 WDQ 搬迁和过期

| 编号 | 场景 | 步骤 | 期望 | 现状 |
|---|---|---|---|---|
| WQ-01 | 每次查询行数 | WDQ 插入 3 条要删的过期行，`MQM.ExpiredMessageBatchSize=2`，跑两轮 | 第一轮取 2 条，第二轮取剩下 1 条 | **手动套件** WQ-18、WQ-20（12-07 补，12-08 通过） |
| WQ-02 | 行数热加载 | 运行中改成 100，`RELOAD_GMMS_CONFIG` | 下一轮按 100 取 | **测试环境** |
| WQ-03 | 30 分钟搬进 WDQ | `Redis_RetrieveRedisInterval=30`，MT 提交 30 分钟后没有最终 DR | 匹配数据从 Redis 删掉、写进 WDQ、写标记；之后的通道 DR 由 Core 查 WDQ 匹配 | DrLookupIT 已测搬迁（DL-0x，短间隔）；标记部分 **测试环境** |
| WQ-04 | 快过期的直接写 WDQ | 原消息离过期不到 10 分钟 | 写 WDQ 并写标记，DR 能匹配 | **测试环境** |

### 2.7 F9 结果线程

| 编号 | 场景 | 步骤 | 期望 | 现状 |
|---|---|---|---|---|
| RT-01 | 热加载线程数 | 运行中把 `CoreResult.WorkerMaxPoolSize` 30 → 60，`RELOAD_GMMS_CONFIG` | 5 秒内线程池扩大（`consumer` 日志或线程栈里 `CoreResult` 线程数） | **测试环境** |
| RT-02 | 压测对比 | 7000 TPS 一小时，30/30 与 60/60 | 都稳定；结果积压不增长 | 已做（第十、十一次，《性能测试部署与执行手册》10.12） |

### 2.8 F10 Redis 布局

| 编号 | 场景 | 步骤 | 期望 | 现状 |
|---|---|---|---|---|
| RL-01 | 没有从库的写法 | `_slaves` 写成和 `_masters` 一样 | 启动日志没有 “Redis_..._slaves has N entries” 的 ERROR | **测试环境**（2026-12-05 已看过启动日志） |
| RL-02 | 4 个主库均匀 | 4 个 submit、4 个 report 主库，`StreamShardsDefault=12` | 每个 ssid 的 12 个分片每个主库 3 个；压测时 4 个主库命令数相近 | 已有 MultiMaster4IT MM-00b（12-07 补，回归环境多起 Redis 16384）；压测已看（第十二次） |
| RL-03 | 改主库列表前队列为空 | 改列表前跑 `perf_clean.sh` 或确认所有 stream 为空 | 改后没有找不到的旧 stream | 操作步骤（《两台机器全新部署手册》15） |
| RL-04 | state 主从 | state 主在 B，A 的 8386 当从库 | 复制正常；模块连 B:8376 | **测试环境**（已做） |
| RL-05 | 两台 GmmsConfig 一致 | 两台各 `a2pGmmsConfig.sh check` | 除 ServerIP、NodeID 外一致 | **测试环境**（已做） |

### 2.9 F11 通道不回 DR

| 编号 | 场景 | 步骤 | 期望 | 现状 |
|---|---|---|---|---|
| ND-01 | 不要求通道回 DR | `ChlIsSupportDeliveryReport: No` | submit_sm 的 `registered_delivery=0` | 已有 ClientPduIT PD-05b |
| ND-02 | 成功即发 DELIVERED | 客户要 DR，通道回 resp 成功 | Core 立刻给客户 DELIVERED DR；不写 DR 匹配数据、不写 WDQ 标记 | 已有 NoDrChannelIT ND-02、ND-02b（12-07 补） |
| ND-03 | 长短信 | 客户分 3 段发，合并后发通道 | 客户收到 3 条 DELIVERED DR，每段的 InMsgID 和段号 1～3 | 已有 ND-03（12-07 补） |
| ND-06 | 网关拆分的后几段 | split 2 的那一段回 resp 成功 | 这一段不单独发 DR | 已有 ND-06（12-07 补） |
| ND-04 | 跨 A2P | `OA2P != RA2P` | 照常写 DR 匹配数据，等对方 A2P 回 DR，不立刻发 | 已有 ND-04（12-07 补） |
| ND-05 | 提交失败 | 通道回 REJECTED、不在重试码里 | 客户收到失败 DR | 已有 ND-05（12-07 补） |

### 2.10 F12～F14

| 编号 | 场景 | 步骤 | 期望 | 现状 |
|---|---|---|---|---|
| MR-01 | 注册表 init / add / remove / resume | `a2pctl` 各子命令 | 见用例 | 已有 ModuleRegistryIT、ModuleOpsIT、DrainCoreIT 等 |
| MR-02 | `a2pctl.sh` 脚本 | 两台 `bin/a2pctl.sh` 不带参数 | 打印用法、不连 Redis | **测试环境**（已做） |
| LG-01 | 压测日志级别 | PF013 用例带 `conf.sed/log4j2.xml`，跑一轮 | 跑时 `com.king` 是 info，跑完放回 trace | **测试环境**（已做，第五次起） |
| PC-01 | 消息核对 | 每轮压测后 `perf_count.sh result_{TPS}` | 通道收到 = 客户发出、DR = 发出、没 DR 的 0、resp 失败 0：`COUNT: PASS` | 已做（第十～十二次，手册 10.14） |

## 3. 2026-12-07 补的用例和跑的结果

| 套件 | 新增检查 | 结果（A 上回归环境） |
|---|---|---|
| StreamWriteBatchIT | SWB-11～SWB-14 | 14 项通过 |
| RoutedBatchIT / RoutedBatch3IT | RB-14～RB-21 | 23 / 25 项通过 |
| EarlyDrIT | ED-10c、ED-12、ED-13 | 31 项通过 |
| NoDrChannelIT（新套件，通道 82 配 `ChlIsSupportDeliveryReport: No`） | ND-01～ND-06 | 7 项通过 |
| MultiMaster4IT（`-Dmm.masters=4`，run.sh 多起 Redis 16384） | 4 主库分片均匀 | 12 项通过；MultiMasterIT、MultiMaster3IT 仍 12 / 12 |
| WdqExpiryIT（手动） | WQ-15～WQ-20 | 2026-12-08 连测试服务器 MySQL（临时库）跑：23 项全部通过 |

还没有自动化的：ED-13 的死信部分、WQ-02～WQ-04、RT-01、RL-01/03～05、MR-02、LG-01、PC-01（测试环境或压测里做）。

### 全量回归（2026-12-08，A 上回归环境，`98ccc60`）

| 套件 | 通过 | 失败 | 已知缺陷 | 已知缺陷里通过的 |
|---|---|---|---|---|
| 103 个全部 OK | 2810 | 0 | 25（`known-defects.txt`） | 1（P-02 enquire_link before bind -> ESME_RINVBNDSTS） |

比 2026-12-01 全量（2656 项）多出的 154 项是 12-03～12-08 新加的用例；其他套件结果和以前相同。
