# 减少每条消息 Redis 命令数设计

2026-12-04。代码基于 `6d8581b`，只写设计，不改代码。

背景：
- 《PF013多连接7000TPS积压原因分析》：7000 TPS 时 Redis 主库 CPU 饱和；
- 《Redis换Kafka可行性分析》第 7 节：建议先减少每条消息的命令。

前一轮的统计和已做项见《Redis消息操作次数统计》（2026-11-18）：第 2、3 项、Client 发送标记按批、DR 匹配按批读删、DR 按批写给客户已经做了。本文按现在的代码重新统计，列出剩下的部分。

## 1. 目标

| 指标 | 现在（7000 TPS） | 目标 |
|---|---|---|
| submit 主库：每条 MT 的客户端调用（往返） | 约 5.2 | ≤ 2.8（量大的客户、通道打开合并时；都不打开时约 3.2） |
| report 主库：每条 MT 的客户端调用 | 约 4.2 | ≤ 2.3（同上；都不打开时约 4.0） |
| submit 主库：每条 MT 的命令（含 Lua 内部） | 约 33 | ≤ 24 |
| report 主库：每条 MT 的命令 | 约 42 | ≤ 28 |
| 同样 CPU 下每个主库能处理的消息数 | B 档 CPU 约 2700 条/秒 | 提高 30% 以上（待实测） |

**为什么先减调用次数**：7000 TPS 时，主库进程 CPU 约 96%，其中命令执行（含 Lua）只占约 48%，另一半是网络收发、协议解析、AOF 和复制（《PF013多连接7000TPS积压原因分析》4.2、《Redis换Kafka可行性分析》第 4 节）。
- 每少一次客户端调用，就同时省掉一次网络往返、一次 Lua 调用的固定开销，以及 a2p 线程的一次同步等待；
- Lua 内部的命令很便宜（每条 1～4 µs），减它们是第二优先。

## 2. 现状

数据来源：
- 7000 TPS 诊断那轮（`perf_step_PF013_1204_0924`）在稳定期抓的 1 秒 `MONITOR`（A 上 `diag_7000A/monitor_8387.txt`、`monitor_8388.txt`），以及 136 秒的 `INFO commandstats`；
- 每条 MT 的数 = 次数 ÷ 同一秒里这个主库上的 MT 数。8387 按 `XADD stream:mt:routed`（1715）算，8388 按 `XADD stream:core:inbound-dr`（1610）算；
- 那一轮有积压，每批读到的条数比正常多，所以“每批一次”的调用偏少，正常负载时会多一些。

### 2.1 submit 主库（8387，每条 MT 约 5.2 次调用、约 33 条命令）

| 每条 MT 的调用 | 谁 | 调用 | Lua 内部的命令（每条） | 说明 |
|---|---|---|---|---|
| **1.06** | Server | `xaddWithDoorbell` 写 `mt:pending` | XADD、SADD `idx:streams`、ZADD 门铃 | **每条一次**（第 3.1 节） |
| **1.00** | Core | `PRODUCE_ONCE_LUA` 写 `mt:routed` | HGET 标记、XADD、SADD、ZADD 门铃、SETEX outbox 消息体、ZADD outbox 超时、SETEX outbox meta、HSET 标记 | **每条一次**（第 3.2 节） |
| **0.97** | Core | outbox 认领（`CoreOutboundOutboxManager.CLAIM_LUA`） | EXISTS、DEL（消息体和 meta）、ZREM、SETEX `:done` | **每条一次**，结果到达时（第 3.2 节） |
| **0.55** | Core | HSET `core:mt:{id}`（不在 Lua 里） | — | 处理过程中立即写的标记（写到别的主库的 `p:`、`x:`、`delivery#`） |
| 0.15 + 0.14 | Core | 按批认领、按批确认 `mt:pending`（`StreamAttempt`） | 认领每条：HEXISTS、HGET、HSET、EXPIRE、HGETALL；确认每条：XACK、XDEL、DEL 标记 | 每批一次，但**每条 5 + 3 条命令**（第 3.3 节） |
| 0.24 + 0.24 | Client | 发送标记按批认领、按批确认（`ClientSendMarker`） | 认领每条：GET、SET；确认每条：XACK、XDEL、DEL | 已按批 |
| 0.36 | Core、Client | XREADGROUP | — | 每批一次 |
| 约 0.3 | Core、Client | 门铃 ZRANGE、取门铃 Lua（XLEN、ZREM）、XCLAIM、PING | — | 轮询和每批一次 |

Lua 内部命令里最多的：
- `SADD idx:streams` 每条 2.06；
- `core:mt:{id}` 的 HSET、HGET、HGETALL、HEXISTS、EXPIRE、DEL 每条约 6；
- outbox 每条 7；
- `client:sent` 每条 3。

### 2.2 report 主库（8388，每条 MT 约 4.2 次调用、约 42 条命令）

每条 MT 在 report 主库上有 2 条结果：通道的 submit 结果和客户的 DR 结果。

| 每条 MT 的调用 | 谁 | 调用 | Lua 内部的命令（每条） | 说明 |
|---|---|---|---|---|
| **1.00** | Client | `xaddWithDoorbell` 写 `core:inbound-dr`（通道 DR） | XADD、SADD、ZADD | **每条一次**（第 3.1 节） |
| **0.97** | Client | `xaddWithDoorbell` 写 `core:results`（submit 结果） | XADD、SADD、ZADD | **每条一次**（第 3.1 节） |
| **1.11** | Server | `RESULT_AND_ACK_LUA`（客户 DR 的结果，同时确认 `dr:pending`） | XADD、SADD、ZADD、XACK、XDEL | **每条一次**（第 3.1 节） |
| 0.41 | Core | `DrLookup.PUT_LUA` | SETEX `drl:*`、ZADD `drl:due:at` | 每条 submit 结果一次，按 outMsgId 分到 3 个主库（第 3.5 节） |
| 0.07 + 0.07 + 0.04 | Core | 按批认领、确认 `core:results`、`core:inbound-dr`（`StreamAttempt`） | 每条：HEXISTS、HGET、HSET、EXPIRE、HGETALL；确认：XACK、XDEL、DEL | `core:att:*` **每条 MT 合计约 8.7 条命令**（第 3.3 节） |
| 0.06 | Core | `PRODUCE_DR_BATCH_LUA` 写 `dr:pending` | 已按批 | — |
| 0.12 | Core | MGET / GET `drl:*`，删除 Lua | 已按批 | 删除时每条 3 条：DEL、ZREM `drl:due:at`、ZREM `drl:due`（旧） |
| 约 0.3 | 各模块 | XREADGROUP、门铃、PING | — | 轮询和每批一次 |

Lua 内部命令里 `SADD idx:streams` 每条 3.4。

## 3. 设计

### 3.1 写 stream 按批（Server、Client）

**现在**：
- Server 每收到一条 submit_sm，调一次 `xaddWithDoorbell` 写 `mt:pending`，写成功后回 submit_sm_resp；
- Client 每收到一条 submit_sm_resp、deliver_sm，各调一次写 `core:results`、`core:inbound-dr`；
- Server 每收到一条 deliver_sm_resp，调一次 `RESULT_AND_ACK_LUA`。

这四处占了 submit 主库每条 MT 1 次调用，report 主库每条 MT 约 3 次调用。

**改法**：每个进程每个主库一个写入合并器（`StreamProduceBatcher`）。
- 调用方把（stream、门铃、字段，以及可选的确认目标）交给合并器，拿到一个 future，等它完成；
- 合并器按目标主库分组，前一批在途时攒、返回后一次发出（3.1.1），每批最多 `StreamWriteBatchMax` 条（默认 64）。一次可以写不同客户的 stream，只要都在同一主库，key 都在 KEYS 里；
- Lua：对每一项执行 XADD、ZADD NX 门铃（门铃新加时才 SADD，见 3.4），有确认目标就 XACK + XDEL；
- 返回每一项的 id 和确认结果，合并器逐个完成 future。

调用方的语义不变：
- Server 仍是写成功后才回 submit_sm_resp，失败时回错误码，和现在一样；
- Client 写结果、写 DR 成功后才确认通道；
- `RESULT_AND_ACK` 的“写结果和确认在一起”，在批里仍是同一条 Lua 内完成。

| 项 | 说明 |
|---|---|
| 延时 | 没有在途的写入时不等；有时最多等前一批的一次往返，上限 `StreamWriteBatchMaxWaitMs`（5 ms）。客户的 MT 默认不参加，要在 cm 里配 `StreamWriteBatch:1` 才参加（3.1.1） |
| 崩溃 | 还在合并器里、没写进去的消息还没回 resp，客户或通道会重发，和现在进程崩溃时一样 |
| 失败 | 一次 Lua 失败（连接断开、超时、脚本出错），这一批全部按失败处理，和现在单条失败的处理相同：Server 回错误码，客户重发；Client 不确认，通道重发 |
| 关掉 | 默认就不合并（`StreamWriteBatchDefault=0`），四处都和现在一样每条一次；按客户、通道在 cm 里配 `StreamWriteBatch:1` 打开，或者把全局默认改成 1 |

**一批里有一项失败**：每一项用 `redis.pcall` 写，一项的 XADD 出错（key 类型不对）只让这一项失败，同批的其他项照常写入、各自返回结果，不会出现“写进去了却报失败”。整个调用失败（连接断开、超时）时整批按失败处理；这时 Lua 可能已经执行完，只是结果没回来，和现在单条写入的情况相同：MT 由 Core 的判重和 outbox 挡住重复外发，submit 结果、DR 由 outbox 认领和 DR 匹配数据去重。

**预计省**：合并器在每个进程里，所以一批的条数要按“这个进程写这个主库”的量算。7000 TPS 时，每个主库每秒约 2300 条 MT，2 个 Server 各写一半，每个 Server 每 2 ms 约 2.3 条；Client 同理。
- submit 主库：每条 MT 约 1 次调用，变成约 0.3～0.5 次；
- report 主库：约 3 次，变成约 1～1.5 次。

用 3.1.1 的“前一批在途时攒”的方式，Redis 越忙、每次往返越长，攒到的条数越多，高负载时省得更多。

### 3.1.1 能不能按客户配置

**能**，而且有必要：客户对 submit_sm_resp 的延时敏感程度不一样。
- 有的客户（OTP）一个 bind 只有很小的窗口，每条都等 resp 再发下一条，回 resp 慢 2 ms，这个 bind 的速率就明显下降；
- 营销客户窗口大，多等 1～2 ms 没有影响，量也大，批的收益主要来自它们。

不过“按客户配置”只能决定**这个客户的消息愿意等多久**，**不能按客户分组成批**。原因：

| 分组方式 | 7000 TPS 时每 2 ms 一批的条数 | 说明 |
|---|---|---|
| 按客户分组（每个客户自己攒） | 约 0.2～0.5 | 10 个发送客户、每个约 700 条/秒；一个客户的 12 个分片分在 3 个主库，再分到 2 个 Server，每个 Server 每个主库约 120 条/秒，2 ms 内平均攒不到 1 条。2000 个客户、每个量更小时更攒不起来 |
| 按主库分组（不同客户混在一批） | 约 2.3（每个 Server） | 一个 Lua 可以写不同客户的 stream，只要它们在同一主库 |

所以合并器仍按（进程、主库）分组，批里混着不同客户的消息；客户配置只决定每条消息进合并器后最多等多久。

**合并方式：前一批在途时攒（group commit）**，不按固定时间等：
- 一个主库没有在途的写入时，新来的一条**马上发**，不等；
- 有写入在途时，新来的先排着；在途的那次返回后，把排着的一次发出去。每个主库最多同时 `StreamWriteBatchInFlight` 次在途（默认 2）。

这样做的好处：
- 低负载时没有额外延时；
- 高负载时，每批的条数等于一次往返期间到达的条数，Redis 越慢，批越大，自动多省；
- 额外延时最多是前一批的一次往返（7000 TPS 时，B 上的主库约 1～2 ms，A 上忙的时候 4～18 ms，见《PF013多连接7000TPS积压原因分析》4.1），不是固定的 2 ms。

**客户配置**：cm 里每个客户、通道的块（和 `StreamShards` 一样是 ssid 级别的项）：

| cm 项 | 取值 | 作用 |
|---|---|---|
| `StreamWriteBatch` | 不配或 `-1`：用 GmmsConfig 的 `StreamWriteBatchDefault`（**默认 0，不参加**）；`1`：参加合并；`0`：不参加 | 默认所有客户、通道的写入都不排队，来了直接单独写一次 Lua，和现在一样。量大、对延时不敏感的客户（营销）和它们走的通道，在 cm 里配 `1` 才参加合并。全局默认改成 1 时，对延时敏感的客户（OTP）配 `0` 排除 |
| `StreamWriteBatchMaxWaitMs` | 不配：用 GmmsConfig 的 `StreamWriteBatchMaxWaitMs`（默认 5） | 参加合并时最多排多久。到时间还没轮到（在途的批迟迟不返回），就自己单独发 |

各写入点按哪个 ssid 取配置：

| 写入点 | 按谁的配置 | 延时是否影响对方 |
|---|---|---|
| Server 写 MT（`mt:pending`） | 客户（`OSsID`） | **影响**：写完才回 submit_sm_resp |
| Server 写客户 DR 的结果（`RESULT_AND_ACK`） | 客户 | 不影响：客户的 deliver_sm_resp 已经收到了 |
| Client 写 submit 结果（`core:results`） | 通道（`RSsID`） | 不影响通道；只是 Core 晚 1～2 ms 收到结果 |
| Client 写通道 DR（`core:inbound-dr`） | 通道 | 不影响通道（Client 写完才回 deliver_sm_resp，晚 1～2 ms）；DR 晚 1～2 ms 到客户 |

实际只有第一行的延时客户能感觉到。四处用同一个全局默认 `StreamWriteBatchDefault`（默认 0，不合并），各自按上表的 ssid 读 cm 的 `StreamWriteBatch` 覆盖：
- 客户配了 `1`：它的 MT 和它的 DR 结果都参加合并；
- 通道配了 `1`：它的 submit 结果和 DR 都参加合并。

一批里混着参加合并的不同客户、通道的消息；不参加的单独写，不排队。

**生效方式**：
- 每条消息写入时，从已加载的 `A2PCustomerInfo` 读这两个值，不访问 Redis；
- 改 cm 后 `RELOAD_CUSTOMER` 就生效，下一条消息按新值处理；
- GmmsConfig 的 `StreamWriteBatchDefault`、`StreamWriteBatchMaxWaitMs`、`StreamWriteBatchMax`、`StreamWriteBatchInFlight` 都加入热加载白名单。

**和 3.1 原来写法的区别**：
- 不再用固定的 `StreamProduceBatchMs`（2 ms）；
- `StreamProduceBatchMax` 改名为 `StreamWriteBatchMax`（每批最多 64 条），和客户级的项统一叫 `StreamWriteBatch*`。

实现时以本节为准。

**要验证的**：
- 只有一个在途批时，单个 Server 能不能写得够快：一次往返 1～2 ms，一批 64 条，上限约 3 万～6 万条/秒，够用；
- 配成 `0` 的客户很多、量又大时，就退回到现在每条一次。启动日志里打印配成 `0` 的 ssid 个数，按量提醒。

### 3.2 Core 写出和 outbox 认领按批

**现在**：
- Core 处理 `mt:pending` 时一批读多条，但每条 MT 路由后单独调一次 `PRODUCE_ONCE_LUA` 写 `mt:routed`（同时写 outbox）；
- submit 结果按批读，但每条结果单独调一次 outbox 认领。

**改法**：

1. **`PRODUCE_ONCE` 按批**。和 DR 按批写给客户（`PRODUCE_DR_BATCH_LUA`、`CoreInboundDrBatchProduce`）的做法一样：
   - 一批 MT 处理过程中，写 `mt:routed` 先记在本批的待写列表里；
   - 这一批处理完、确认之前，按目标主库每个主库一次 Lua 写完。逐项的判重、outbox、标记和现在的单条脚本相同；
   - 没写进去的项（Lua 失败）这批不确认，等重投。
2. **outbox 认领按批**：
   - 一批 submit 结果开始处理前，把这批所有结果的 outbox key 按主库分组，每个主库一次 Lua 认领，返回每条的 FIRST、STALE 或 UNTRACKED；
   - 处理时用这个结果，不再逐条认领；
   - 认领在处理之前做，和现在单条的时序相同：一条结果被认领后 Core 崩溃，重投时认领返回 FIRST（`:done` 里记的是同一个结果 id），会照常处理。

**有些写出要立即做**：
- 改道、重发这些通过 `markDoneNow` 立即写标记的路径，不进批；
- 被通道限速挡下、进 hold 的消息（`produceHold`）也不进批。

**预计省**：submit 主库每条 MT 约 2 次调用变成约 0.2～0.5 次（看每批的条数）。

### 3.3 StreamAttempt 认领少写

**现在**：按批认领（`StreamAttempt.CLAIM_BATCH_LUA`）对每一条执行 HEXISTS `_done`、HGET 租约、HSET 租约、EXPIRE、HGETALL，确认时再 DEL 标记。
- 这样每条消息、每个 stream 至少 6 条命令；
- 一条 MT 要经过 `mt:pending`、`core:results` 两次、`core:inbound-dr` 一次，合计约 24 条。

**改法分两步**：

1. **调整脚本**（风险小）：
   - 先 `HGETALL` 一次，从结果里取 `_done` 和租约，不再单独 HEXISTS、HGET；
   - 标记不存在（第一次投递，绝大多数情况）时只 HSET 租约 + EXPIRE，不用再 HGETALL；
   - 每条从 5 条命令变成 3 条，返回的内容不变。
2. **第一次投递不写租约**（要验证）：
   - 用 `XREADGROUP ... >` 读到的是第一次投递，同一条只会交给一个消费者。这时租约的作用（挡住别的 Core 同时处理）由待确认列表本身的空闲时间承担：别的 Core 要等它空闲超过 `CoreMtLeaseMs`，才能用 XCLAIM、XAUTOCLAIM 接管，这和租约的超时判断等价；
   - 所以第一次投递时不调认领脚本，标记在第一次 HSET 进度时才创建（多数消息按 `CoreStreamAttemptBatchFlagsInMemory` 根本不写），确认时也不用 DEL；
   - 只有 XCLAIM、XAUTOCLAIM 接管来的条目（重投）才走完整的认领。
   - **要确认的**：
     - 自动认领的空闲阈值是否在所有消费路径上都不小于 `CoreMtLeaseMs`；
     - 处理很慢的批：现在认领后超过 `CoreMtLeaseMs` 的一半，会照常把标记写进 Redis，防止被别的 Core 接管；不写租约后，要改成用 `XCLAIM ... JUSTID` 刷新这些条目的空闲时间，需要验证；
     - `AttemptBatchIT` 的崩溃用例全部通过。

**预计省**：
- 第 1 步：submit 主库每条 MT 少约 2 条命令，report 主库少约 4 条；
- 第 2 步：再分别少约 4 条、约 7 条。

### 3.4 `idx:streams` 只在门铃新加时写

**现在**：每次 XADD 后都 `SADD idx:streams {stream}`。这个集合用来列出所有 stream，供自动认领、积压监控等使用，不用 SCAN（《Redis CPU瓶颈分析》第 5 节第 3 项）。
- stream 的 key 写过一次后就一直存在（XDEL 不删 key），集合里本来就有它，以后再加都是空操作；
- 每条 MT 在 submit 主库上 2 次，report 主库上 3.4 次。

**改法**：所有写 stream 的 Lua 改成 `if redis.call('ZADD', 门铃, 'NX', score, stream) == 1 then redis.call('SADD', 'idx:streams', stream) end`。也就是只在 stream 从空变成有消息、门铃新加的时候写。

**集合缺了怎么办**：集合会被各模块的全量 SCAN 校正（启动时一次，之后每 `RedisStreamIndexFullScanMinutes` 一次，默认 60 分钟）。只有在门铃已经存在、但集合里没有这个 stream 时，它才会漏列，例如有人手工删了集合，或者从旧版本升级。
- 升级当次：每个模块启动时的全量 SCAN 会补上；
- 代码里只有 `StreamQueueManager` 第 1890 行会 SREM，它删的是已经不存在的 stream。

**预计省**：
- submit 主库每条 MT 约 2 条命令，report 主库约 3.4 条。都在 Lua 内部，每条约 1 µs；
- 合计约占这两个主库命令执行时间的 3%～5%。改动只是一行。

### 3.5 其他小项

| # | 改法 | 每条 MT 省的命令 | 主库 |
|---|---|---|---|
| a | outbox 认领用 `DEL` 的返回值判断（大于 0 即存在），去掉 EXISTS | 1 | submit |
| b | `DrLookup` 删除时不再 `ZREM drl:due`（旧版本的到期集合）。启动时检查到它不存在或为空，就不再传这个 key | 1 | report |
| c | `DrLookup.PUT_LUA` 和这条 submit 结果的处理放进同一批：一批结果处理完后，每个主库一次 Lua 写完这批的 DR 匹配数据（和 3.2 一样，在确认之前写） | 调用约 0.4 → 约 0.05 | report |
| d | Core 立即写的进度标记（`core:mt` 的 HSET，每条 MT 约 0.55 次调用）：同一批里同一主库的合并成一次 `HSET` 多字段，或者用 pipeline 一次发出 | 调用约 0.55 → 约 0.15 | submit |
| e | Client 发送标记的认领：GET + SET 合成一条要用 `SET ... GET` 后判断，但它会无条件覆盖，判断后还要写回，**不做** | — | — |

### 3.6 不改的

- `PRODUCE_ONCE` 的判重 HGET、outbox 的消息体副本：它们防的是 Core 崩溃后重复外发（要花钱、用户会收到两条），留着。
- 门铃的 ZRANGE、ZPOPMIN 和取门铃 Lua（XLEN + ZREM）：每批一次，7000 TPS 时每条 MT 只有零点几次。
- 延时 DR、假 DR 超时的轮询扫描：和消息数无关。

## 4. 效果估计

把第 2 节的数按各项的改法折算，没有实测。
- Core 侧“每批一次”的调用，按每批 5 条估算；
- 3.1 的写入，按每个进程每批 2～3 条估算（3.1.1）。Redis 越忙，批越大，实际会省得更多；
- 表里的数按“发送量大的客户和它们走的通道都在 cm 里打开了 `StreamWriteBatch:1`”估算。一个都不打开时（默认），3.1 的四处写入仍是每条一次：submit 主库约 3.2 次调用（多约 0.6 次），report 主库约 4.0 次（多约 1.9 次，report 主库上的省量大部分来自 3.1）。

| 主库 | 现在：调用 / 命令 | 做 3.1 + 3.2 + 3.5 后 | 再做 3.3 第 1 步 + 3.4 | 再做 3.3 第 2 步 |
|---|---|---|---|---|
| submit | 5.2 / 33 | **约 2.6** / 约 31 | 约 2.6 / 约 27 | 约 2.6 / 约 23 |
| report | 4.2 / 42 | **约 2.1** / 约 41 | 约 2.1 / 约 34 | 约 2.1 / 约 27 |

对 CPU 的影响按两部分估算：
- **网络收发、协议解析**（约占进程 CPU 的一半）：大致和客户端调用次数成正比，两个主库都减少约 50%；
- **命令执行**（另一半）：Lua 调用的固定开销随调用次数减少，内部命令减少 20%～35%。

合起来，主库 CPU 预计下降 30%～45%，每个主库能处理的消息数提高 40% 以上。这是估算，以第 6 节的实测为准。

Core、Server、Client 这边也会受益：同步往返少了，每个线程等 Redis 的时间少了。`SmppServerInboundMaxInFlightPerSsid` 下每个客户能处理的速率会提高。

## 5. 实施顺序和开关

| 步 | 内容 | 新增的配置项（GmmsConfig） | 改动 | 风险 |
|---|---|---|---|---|
| 1 | 3.4 `idx:streams`；3.5 a、b | 无 | 小，只改脚本 | 小 |
| 2 | 3.3 第 1 步：认领脚本调整 | 无 | 小，只改脚本 | 小 |
| 3 | 3.1 写 stream 按批（Server 写 MT、Client 写结果和 DR、Server 写 DR 结果） | GmmsConfig：`StreamWriteBatchDefault`（默认 0：四处都不合并）、`StreamWriteBatchMaxWaitMs`（5）、`StreamWriteBatchMax`（64）、`StreamWriteBatchInFlight`（2）；cm：`StreamWriteBatch`、`StreamWriteBatchMaxWaitMs`（3.1.1） | 中：新的合并器，4 个调用点 | 中：延时、失败时整批处理 |
| 4 | 3.2 Core 写出和 outbox 认领按批；3.5 c、d | `CoreRoutedBatchProduce`（默认 true）、`CoreOutboxBatchClaim`（默认 true） | 中：参照 `CoreInboundDrBatchProduce` | 中：崩溃时的去重路径 |
| 5 | 3.3 第 2 步：第一次投递不写租约 | `CoreStreamAttemptLeaseOnRedeliveryOnly`（默认 false，验证后改 true） | 中 | 较高：重复处理的边界 |

- 每一步单独提交、单独跑回归和压测，便于回退；
- 新增的配置项都要支持热加载（加入 `GmmsUtility` 的热加载白名单），在下一批合并时生效，并同步写进《配置项说明》（作用、默认值、所在文件、生效方式）；
- 升级不要求队列为空：脚本只是写法变了，key 和数据格式不变。第 5 步要求所有 Core 同时升级（新旧 Core 混跑时，旧 Core 会对没有租约的条目照常处理，不会出错，但第 5 步的收益要全部升级后才有）。

## 6. 验证

### 6.1 回归

| 范围 | 用例 |
|---|---|
| 写入按批 | 新增：满批、超时成批、Lua 失败整批报失败、关掉后的行为；Server 写失败回错误码；`ServerBatch*IT`、`Batch*IT` |
| Core 写出、outbox | `AttemptBatchIT`（含崩溃用例 AB-04）、`DrBatchLookupIT`、`CoreDrFlowIT`、`CoreE2EIT`；outbox 超时扫描用例 |
| 租约（第 5 步） | 新增：处理超过 `CoreMtLeaseMs` 被别的 Core 接管、处理中进程被杀、重投后不重复外发、不重复给客户发 DR；`MultiMasterIT`、`MultiMaster3IT` |
| 全量 | `regression/run.sh` 全部通过 |

### 6.2 压测

用 PF011（2 台、4 个 Core、3 个主库）和 PF013（2000 个账号，`conf.sed/log4j2.xml` 已带上）各跑一轮。每一步做完后，在同样的 TPS 下对比：
- `CONFIG RESETSTAT` 之后 60～120 秒的 `INFO commandstats`：调用次数和命令数（每条 MT）、evalsha 平均耗时；
- 主库进程 CPU、`redis-cli --latency`；
- 积压增长、提交 → 通道和 DR → 客户的延时，以及被拒的条数。

达标条件：第 1 节的目标；PF011 的 8000 档、PF013 的 7000 档积压不增长。

## 7. 风险

| 风险 | 在哪一步 | 应对 |
|---|---|---|
| 合并器让单条延时变长 | 3 | 没有在途写入时不等；客户的 MT 默认不合并，只给 cm 里配了 `StreamWriteBatch:1` 的客户打开 |
| 一次 Lua 失败影响一整批 | 3、4 | 失败的批按现有单条失败的处理重试或回错误码；Lua 开头先检查 key 类型，避免中途失败 |
| 按批写出改变了崩溃时哪些副作用已经发生 | 4 | 沿用 `CoreInboundDrBatchProduce` 已验证的模式：确认之前写出，没写出的不确认 |
| 不写租约后同一条被两个 Core 同时处理 | 5 | 默认关；只有确认自动认领的空闲阈值不小于租约时间、处理中能续期后才打开；回归里加专门的并发用例 |
| 集合 `idx:streams` 漏项 | 1 | 全量 SCAN 校正（启动和每 60 分钟）；积压监控里加一项“门铃里有、集合里没有”的检查 |

## 8. 实现记录

| 步 | 状态 | 说明 |
|---|---|---|
| 1 | 已实现（2026-12-04） | 写 stream 的 6 段 Lua（`xaddWithDoorbell`、`PRODUCE_ONCE`、`PRODUCE_DR_BATCH`、`RESULT_AND_ACK`、`RELEASE`、`RELEASE_TO`）改成 ZADD NX 门铃返回 1 时才 SADD `idx:streams`；全量校正时 stream 已不存在的，用一段 Lua 同时删掉集合成员和残留的门铃（`UNINDEX_GONE_STREAM_LUA`，脚本里再检查一次 stream 不存在）。outbox 认领用 `DEL 消息体 meta` 的返回值判断，去掉 EXISTS。DR 匹配数据删除不再 ZREM `drl:due`，残留成员由 MQM 任务认领时清掉。回归：`BacklogDoorbellIT` BD-10～14、`DrLookupIT` DL-10b/c |
| 2 | 已实现（2026-12-04） | StreamAttempt 单条和按批认领改成先 HGETALL，再判断 `_done`、租约，需要时 HSET 租约 + EXPIRE，返回内容不变 |
| 3 | 已实现（2026-12-04），默认关闭 | `StreamWriteBatcher`：每个进程每个主库一个队列，前一批在途时攒（最多 `StreamWriteBatchInFlight` 批在途），排队的第一个线程写下一批，每项 `pcall`。`StreamQueueManager.produce`（`mt:pending`、`core:results:*`、`core:inbound-dr`）和 `produceResultAndAck` 在 stream 的 ssid 参加时走它，调用方不变。配置见 3.1.1、《配置项说明》。回归：`StreamWriteBatchIT`（200 个线程并发写 6 次 Lua，一项失败不影响同批）；`StreamWriteBatchDefault=1` 时 Server、Client、Core 的 13 个套件 488 项通过 |
| 4 | 已实现（2026-12-05） | **routed MT 按批写**（`CoreRoutedBatchProduce`，默认 true）：`MTStreamConsumer` 处理一批时，`produceOnce` 写 `mt:routed` 改为记下（`deferRouted`），这批处理完、确认前每个 submit 主库一个 Lua（`PRODUCE_ROUTED_BATCH_LUA`：判重、XADD、门铃、outbox、防重字段）；routed 流和标记不在同一主库时，防重字段写在那里的标记副本 `{标记}:mt`（带过期，确认后删），所以 3.5 d 的立即补写（`flushNow` 的 HSET）也不再需要；单条重投时 `PRODUCE_ONCE_LUA` 多查一次这个副本（KEYS[7]，只读）。写失败的条目从这批的确认里去掉（`Batch.unfinish`），留给重投。**outbox 按批认领**（`CoreOutboxBatchClaim`，默认 true）：`ResultStreamConsumer` 一批里两条以上的 submit 结果，处理前按主库一个 Lua 认领（`CLAIM_BATCH_LUA`）。3.5 c（DR 匹配数据按批写）**没有做**：`DrLookup.put` 的调用方要用写入结果决定是否转 DB，推迟写入要改调用方，留到后面。回归：`RoutedBatchIT`、`RoutedBatch3IT`（3 个主库：副本路径、确认前崩溃后单条重投不重复、按批认领 FIRST / STALE）；Core 相关 25 个套件 700 项通过；`CoreFailoverIT` FT-06k 的前提改为发 3000 条、200 ms 时杀进程（Core 变快后 1500 条有时在 400 ms 内就处理完） |
| 5 | 不做（2026-12-05） | |

## 9. 压测结果（2026-12-05）

7000 TPS、PF013（2000 个客户和通道建连接、10 对发送）、两台机器、3 个主库，第 1～4 步都打开（含 `StreamWriteBatchDefault=1`），和改动前同条件对比（《性能测试部署与执行手册》10.12 第七次）：

| 项 | 改动前 | 改动后 |
|---|---|---|
| 每条 MT 的客户端调用（1 秒 MONITOR） | submit 约 5.2，report 约 4.2 | submit 约 3.8，report 约 3.1 |
| report 主库 136 秒内的命令 | 1487 万（A）/ 1518 万（B） | 1180 万 / 1085 万（-21% / -29%） |
| 提交 → 通道 p99 | 696 ms | 149 ms |
| 积压增长 | +775/s | +818/s |
| Redis 主库 CPU | A 89～91%，B 80～82% | A 87～89%，B 70～78% |

- 少了约 1/4 的调用、20%～30% 的 report 命令，比第 4 节的估计（调用少 50%）少：写 stream 合并平均每次只合到 1.1～1.4 条（`StreamWriteBatchInFlight=2` 下多数写入不用排队），Core 写 routed 每批约 1.7 条，删除标记副本每条 MT 多约 0.4 次调用；
- 吞吐没变：A 的 4 个主库仍被 CPU 争抢卡在 87%～89%，Core 处理 DR 和结果的积压照旧。要提高 7000 TPS 下的吞吐，先做部署上的调整（A 的一个 report 主库挪到 B），命令数的优化在 B 档 CPU 上才体现得出来；
- 可以继续的：`StreamWriteBatchInFlight=1` 让合并更多；标记副本的删除并进下一次写入；DR 匹配数据按批写（3.5 c）。

再加上部署调整（report 主库 A:8398 换到 B，A 上只留 1 个 report 主库）和 `StreamWriteBatchInFlight=1`：7000 TPS 10 分钟**稳定**（积压 -39/s、最多 8.5 万，提交 → 通道 p99 119 ms；《性能测试部署与执行手册》10.12 第八次）。命令数的优化让 B 档 CPU 上的主库有了余量（B 的两个 report 主库 77%～78%），配合把主库从 A 挪走才体现成吞吐。

