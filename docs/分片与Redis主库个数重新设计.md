# 分片与 Redis 主库个数重新设计

> 日期：2026-12-03。状态：**已实现，全量回归通过（2685 项），测试服务器上 4 个 Core、3 个主库压测完成（第 9 节）**；第 7 节确认：`TotalShards=120`、`StreamShardsDefault=12`、先上 3 个主库、上限 8，**不加开关，直接改成新的分布**（2026-12-03 确认）。实现见第 8 节。
>
> 起因：现在的分片是 `TotalShards=64`、每个 ssid 8 个分片（`StreamShardsDefault=8`），submit / report MQ 主库个数只能是 2、4、8，想支持 3 个、5 个主库，并定下“2 个 Server、4 个 Core、2 个 Client”时合适的分片数。
>
> 依据：代码（`ShardHash`、`StreamQueueManager.calculate*ShardId`、`RedisClient.instanceOf`、`DrLookup.placeOf`）、《Redis多主分片设计》、《性能测试部署与执行手册》10.4～10.8 的实测。

## 1. 现在的三个数各管什么

| 数 | 配置 | 现值 | 管什么 |
|---|---|---|---|
| 分片总数 T | `TotalShards` | 64 | 分片号的范围 0～63。**Core、Client 按分片号分工**：`CoreShard.{模块}`、`ClientShard.{模块}` 是连续区间（例 4 个 Core 各 16 个）。`a2pctl` 增减模块时一次迁一个分片 |
| 每个 ssid 的分片数 S | `StreamShardsDefault`（cm 里可按客户 / 通道配 `StreamShards`） | 8 | 一个 ssid 的消息只放进 T 个分片里的 S 个。决定**每个 ssid 有几个 stream**（`stream:mt:pending:{ssid}:{分片}` 等），也就是一个 ssid 最多被几个 Core / Client 同时处理、分到几个主库上 |
| 主库个数 M | `Redis_submit_masters`、`Redis_report_masters` | 各 2 | stream 放在第 `分片号 % M` 个主库上（`RedisClient.instanceOf`） |

**“Server 的 8”不是 Server 的分片数**：Server 没有分片分工，每个 Server 读自己的全部 DR 流 `stream:dr:pending:{客户ssid}:{Server模块}:{分片}`。这里的 8 就是上面的 S：一个客户的 DR 在每个 Server 上分成 8 个 stream，作用是分到几个主库上、让 Server 能并行读。Core 和 Client 的“64”是 T。

一个 ssid 的 S 个分片号怎么取（`ShardHash.of`）：从按 ssid 算出的偏移开始，每隔 `T / S + 1` 取一个，即 64、8 时间隔 9；同一个 key（客户 + 发送方 + 接收方，长短信加参考号）永远落在同一个分片。

## 2. 为什么现在只能 2、4、8 个主库

主库是 `分片号 % M`，一个 ssid 的 8 个分片间隔 9：

- **M = 3**：9 是 3 的倍数，一个 ssid 的 8 个分片**全在同一个主库上**；
- **M = 5**：9 ≡ 4（mod 5），8 个分片分到 5 个主库是 2、2、2、1、1；
- M = 2、4、8 才均匀。

一个 ssid 不均影响很大，因为流量集中在少数 ssid：压测里营销通道占八成。实测也是这样：3 个 report 主库时一个 95%、另一个 57%（10.5 节），5 个时第 5 个 89%、其他 71%～77%（10.8 节）。

按单个 ssid 算的不均程度（“最多 / 平均”，1.00 = 均匀；左边是所有 ssid 里最差的，右边是平均）：

| 现在（T=64、S=8、间隔 9、`分片 % M`） | 最差 / 平均 |
|---|---|
| 主库 M=2、4、8 | 1.00 / 1.00 |
| 主库 M=3 | **3.00** / 2.16 |
| 主库 M=5 | 1.88 / 1.60 |
| 3 个 Core（连续区间） | 1.50 / 1.25 |
| 4 个 Core（连续区间） | 1.50 / 1.38 |

另外，间隔 9 是为了让一个 ssid 在 2 个主库之间交替（2026-11-25 起），代价是它在各 Core 之间也不均（上表最后两行），4 个 Core 时一个热点 ssid 可能一个 Core 3 个分片、另一个只有 1 个。

## 3. 新方案

### 3.1 主库按“ssid 内的序号”轮流分配

一个 ssid 的 S 个分片编号 0～S-1（序号 k），主库 = `(ssid 的偏移 + k) % M`。

- 每个 ssid 的分片在主库之间轮流放，只要 S 是 M 的倍数就完全均匀，和 M 是多少无关：**M 可以是 1～8 任意个**（3、5、6 都可以）；
- 偏移按 ssid 算（`hash(ssid) % M`），所以 S 不是 M 的倍数时，“多分到一个”的主库因 ssid 而不同，所有 ssid 加起来仍然均匀；
- 主库只由 key 里的 ssid 和分片号决定：所有放到主库上的 stream key 都是 `前缀:{ssid}[:{模块}]:{分片}`（`mt:pending`、`mt:routed`、`http:submit`、`http:dr`、`mqm:*`、`dr:pending`、`core:inbound-dr`、`core:results`），能从 key 算出来；
- **同址要求不变**：需要在一个 Lua 里同时改的两个 stream（Server 写结果 `core:results:{ossid}:{分片}` 并确认 `dr:pending:{ossid}:{模块}:{分片}`）是同一个 ssid、同一个分片号，新算法下仍在同一个主库。

### 3.2 分片间隔改成 T / S，T 取 120

- 一个 ssid 的分片间隔改成 `T / S`（不再 +1）：S 个分片在 0～T-1 里等距分布，按连续区间分给 Core、Client 时，只要 S 是模块个数的倍数就完全均匀；
- 要求 **S 能整除 T**。T 取 **120**：能被 2、3、4、5、6、8、10、12、15、20、24、30 整除，Core / Client 个数是 2～6、8 时区间都一样大，S 可以取 8、10、12、15、20、24；
- `DrLookup` 的 DR 调度数据按 `Core 分片 % M` 放，T=120 时 M=3、5 也均匀，不用改。

### 3.3 新方案的均匀程度（单个 ssid，最差情况）

| T | S | 主库 M=2 | M=3 | M=4 | M=5 | Client×2 | Core×4 |
|---|---|---|---|---|---|---|---|
| 120 | 8 | 1.00 | 1.12 | 1.00 | 1.25 | 1.00 | 1.00 |
| 120 | 10 | 1.00 | 1.20 | 1.20 | 1.00 | 1.00 | 1.20 |
| 120 | **12** | 1.00 | **1.00** | 1.00 | 1.25 | 1.00 | **1.00** |
| 120 | 15 | 1.07 | 1.00 | 1.07 | 1.00 | 1.07 | 1.07 |
| 120 | **20** | 1.00 | 1.05 | 1.00 | **1.00** | 1.00 | 1.00 |
| 120 | **24** | 1.00 | 1.00 | 1.00 | 1.04 | 1.00 | 1.00 |

（上面是一个 ssid 单独看；很多 ssid 加起来，因为偏移按 ssid 不同，主库之间基本都是均匀的。）

## 4. 2 个 Server、4 个 Core、2 个 Client 时的推荐

| 项 | 3 个主库 | 5 个主库 |
|---|---|---|
| `TotalShards` | 120（每个 Core 30 个，每个 Client 60 个） | 120 |
| `StreamShardsDefault` | **12**：每个 ssid 在每个 Core 3 个分片、每个主库 4 个、每个 Client 6 个，全部均匀 | **12**（普通 ssid）；流量大的客户、通道在 cm 里配 `StreamShards=20`（每个主库 4 个、每个 Core 5 个，全部均匀） |
| 每个 ssid 的 stream 数 | 12（现在 8） | 普通 12，大流量 20 |
| Server | 不用配：每个 Server 读自己的 DR 流，每个客户每个 Server 12 个 stream | 同左 |

- 为什么不直接把 S 设成 20、24：stream 个数 = ssid 数 × S。客户、通道多时 stream 太多，门铃扫描（`RedisStreamDoorbellScanLimit`）和自动重投扫描都会变慢（《多连接性能分析与优化设计》3.1：2000 个客户 × 64 个分片时有 77 万个 stream）。所以默认用 12，只给少数流量大的 ssid 配大的 S。
- **想同时兼顾 3 和 5 个主库**：流量大的 ssid 配 `StreamShards=24`，对 2、3、4、6、8 个主库和 2、3、4、6、8 个 Core 都均匀，5 个主库时最差 1.04。
- submit 和 report 的主库个数可以不同。实测 report 更忙（DR 和结果都在上面），可以 submit 3 个、report 5 个。

### 4.1 stream key 会增加多少（2000 个客户和通道）

key 数只和 **S** 有关，和 `TotalShards` 无关：一个 ssid 的 stream 只用它自己的 S 个分片，T 从 64 改成 120 不会多出 key。stream 在第一次写入时创建，清空后不删除（只从门铃里去掉），所以按“有过流量的客户、通道”算，每个 ssid 每类 stream 有 S 个：

| 类型 | stream | 每个 ssid 的个数 |
|---|---|---|
| 客户（SMPP） | `mt:pending:{客户}:{分片}` | S |
| | `core:results:{客户}:{分片}` | S |
| | `dr:pending:{客户}:{Server}:{分片}` | S × 连过的 Server 数（2 个 Server 都连过就是 2S） |
| | `mqm:submit:` / `mqm:report:{客户}:{分片}`（有 MQM 重发时才有） | 各 S |
| 客户（HTTP） | `http:dr:{客户}:{分片}` 代替 `dr:pending` | S |
| 通道 | `mt:routed:{通道}:{分片}`（HTTP 通道是 `http:submit`） | S |
| | `core:inbound-dr:{通道}:{分片}` | S |

所以一个客户平时 4S 个（两个 Server 都连过；有 MQM 重发时最多 6S），一个通道 2S 个。例：1500 个客户 + 500 个通道：

| | S=8（现在） | S=12 | 增加 |
|---|---|---|---|
| 客户 1500 × 4S | 48000 | 72000 | +24000 |
| 通道 500 × 2S | 8000 | 12000 | +4000 |
| **合计** | **56000** | **84000** | **+28000（+50%）** |
| 客户都有 MQM 重发时的上限（6S） | 80000 | 120000 | +40000 |
| 2000 个全是客户、6S 的极端情况 | 96000 | 144000 | +48000 |

影响：

- **内存**：一个空 stream 加一个消费组按 1 KB 量级估算，+28000 个约 30 MB，分摊到各主库上，相比每个主库 3 GB 可以忽略；
- **扫描**：门铃只记有消息的 stream，空 stream 不增加读取的工作；但 `idx:streams` 的成员数、按索引的全量检查（`RedisStreamIndexFullScanMinutes`）、自动重投扫描的 stream 数都按 +50% 增加；
- 对比：分片之前每个 ssid 用全部 64 个分片，2000 个客户时约 77 万个 stream（《多连接性能分析与优化设计》3.1），S=12 仍然只有它的约 1/10；
- 流量大的 ssid 单独配 `StreamShards=20` / `24` 只影响这几个 ssid，例如 10 个大通道从 12 改成 24，多 10 × 2 × 12 = 240 个；
- **上线时清掉旧 key**：按 8 个分片建的旧 stream 清空后不会自己消失，切换后要删掉（`perf_clean.sh`，或按 `idx:streams` 删除 `XLEN` 为 0 的旧 key 并从索引里去掉），否则新旧两套 key 并存，数量是上表的两倍左右。

### 4.2 3 个和 5 个主库大概能到多少 TPS（估算，要实测）

| report 主库 | 实测 / 估算 | 依据 |
|---|---|---|
| 2 个 | 5000 TPS 稳定，6000 积压 | 10.4：两个 report 主库 6000 档 96%～99%（单线程） |
| 3 个 | 估算约 7000 | 按 2 个时的上限折算，前提是分布均匀（现在 3 个不均，实测只到 6000） |
| 4 个 | 8000 稳定、9000 到边 | 10.6、10.7 |
| 5 个 | 估算受机器 CPU 限制：两台 16 核在 9000 左右已经只剩 20% 空闲 | 10.8 |

所以在现在这两台机器上，**3 个主库是比较合适的一档**（2 → 3 是 1.5 倍，不用一下翻倍到 4）；5 个主库要配合更多机器才有意义。

## 5. 改动

| 位置 | 改动 |
|---|---|
| `ShardHash.of` | 间隔 `T / S`；S 不能整除 T 时取不大于 S 的最大约数，WARN |
| `RedisClient.instanceOf`（`submitMq(key)`、`reportMq(key)`） | 从 key 取 ssid 和分片号，算出序号 k，主库 = `(hash(ssid) % M + k) % M`；需要 ssid 的 S（从 cm 取，和生产者用同一个函数 `ShardHash.shardsOf`） |
| 启动检查 | `TotalShards` 不能被 S 整除、M 大于 8 时打 ERROR |
| `a2pctl`、`[SHARD-CHECK]`、`DrLookup` | 不用改（按分片号工作，和 T、M 无关） |
| 文档 | 《配置项说明》（`TotalShards`、`StreamShardsDefault`、cm `StreamShards`、新项）、《扩容操作手册》第 3 节和第 5 节（主库个数不再限 2、4、8）、《两台机器全新部署手册》 |

**注意**：改一个 ssid 的 `StreamShards` 会改变它的分片和主库，旧 stream 里的积压会找不到主库。所以改 `StreamShards` 要在这个 ssid 没有积压时做（停发或低峰等积压为 0），这一点比 2026-12-03 以前更严格（以前改 S 只影响分片，不影响主库）。

## 6. 上线（一次停机）

改 `TotalShards`、分片间隔、主库映射都会改变“消息在哪个 stream、哪个主库”，和现在改主库个数一样，**要停止接收、清空积压、所有模块一起重启**（《扩容操作手册》第 5 节）：

1. 停止接收，等所有 stream 清空（新版本里分片位置和主库都变了，**旧版本留下的积压新版本读不到**）；
2. 两台都停，部署新版本；
3. 两台的 GmmsConfig：`TotalShards=120`、`StreamShardsDefault=12`、`CoreShard.*` / `ClientShard.*` 按 120 重新切（4 个 Core：0-29、30-59、60-89、90-119；2 个 Client：0-59、60-119）、`Redis_*_masters` / `_slaves` 写 3 个（或 5 个）；Redis 里 `system:core:shards:*`、`system:client:shards:*` 删掉（否则优先于文件）；
4. 删掉按旧分片建的空 stream（4.1 最后一条）；两台全部模块重启；`[SHARD-CHECK]` 覆盖 0-119、不重叠；
5. 压测（PF011）看每个主库的 CPU、每秒操作数是否接近。

## 7. 待确认

| # | 问题 | 建议 |
|---|---|---|
| 1 | `TotalShards` 取 120 还是 60 | 120：能整除 8（以后 8 个 Core / Client）；60 不行。分片多一倍只影响 `a2pctl` 迁移步数（4 → 5 个 Core 要迁 24 个分片，每个十几秒，约 6 分钟） |
| 2 | `StreamShardsDefault` 取 12 | 12：3 个主库、4 个 Core 全部均匀；5 个主库时普通 ssid 最差 1.25，流量大的单独配 20 或 24 |
| 3 | 先上 3 个还是 5 个主库 | 先 3 个（submit 3、report 3，或 report 多一个）；5 个要等加机器 |
| 4a | stream 个数 | S=12 比现在多 50%（2000 个客户和通道约 +2.8 万个 key，4.1）；接受 |
| 4 | 新映射用开关切换，还是直接替换 | **直接替换**（2026-12-03 确认，不加开关）：新版本对所有 `TotalShards`、S 都按新算法，升级时清空所有队列 |
| 5 | 主库个数上限 | 8（和现在一样） |

## 8. 实现（2026-12-03）

| 位置 | 改动 |
|---|---|
| `ShardHash` | `of(ssid, key, T)`：一个 ssid 的分片间隔 `T / S`（`usable`：S 不能整除 T 时取比它小的最大约数，每个组合 WARN 一次 `[SHARD]`）；新增 `masterOf(ssid, 分片, M)` = `(ShardHash.of(ssid, M) + 序号) % M`，序号 = `floorMod(分片 - ssid 的偏移, T) / (T / S)` |
| `RedisClient.instanceOf` | 从 key（`前缀{ssid}[:{模块}]:{分片}`）取 ssid 和分片号，调 `masterOf`；没有分片号的 key（`core:inbound-dr:{ssid}`）仍是 `{ssid} % M`。所有按 key 找主库的地方（`submitMq(key)`、`reportMq(key)`、按主库分组的批量读）都走它 |
| `RedisClient` 启动检查 | 打 `[SHARD]` INFO（T、S、间隔）；S 不能整除 T、主库多于 8 个：ERROR（只记日志，模块照常启动） |
| `DrLookup.placeOf` | 不改（按 Core 分片 % M 放调度数据，读写都只经过它） |
| 测试 | `ShardHashCheck`：SH-04 间隔改为 16（64、4），SH-07 改为按 `masterOf`；新增 SH-08～SH-13（120 个分片下 S=8～24 的间隔；2～8 个主库每个 ssid 最多差 1 个、M 整除 S 时相等；第 4 节表格的数字；2000 个 ssid 在 3、5 个主库上的总体均匀；S 不整除 T；1 个主库）。`MultiMasterIT` 2 个主库那一支改为不写死“分片 0 在主库 0”；加参数 `-Dmm.masters=3`（suites.txt 的 `MultiMaster3IT`）：3 个 submit、3 个 report 主库（16379、16382、16383）、120 / 12，真实的 Server、Core、Client 进程收发 40 条 MT 和 DR，检查客户的 12 个分片每个主库 4 个、结果流和 DR 流同一主库、每个 stream 都在 `instanceOf` 说的主库上、最后没有积压和标记 |
| 文档 | 《配置项说明》（`TotalShards`、`StreamShardsDefault`、cm `StreamShards`、变更记录）、《扩容操作手册》第 3 节和第 10 节、《两台机器全新部署手册》、《不停机增减模块和Redis操作手册》11.6 |

**升级注意**：新版本对现在的 64、8 也会改变分片（间隔 9 → 8）和主库，所以部署新版本本身就要先清空所有队列，不能滚动升级。

## 9. 测试结果（2026-12-03）

- 全量回归：2685 项通过、0 失败（25 项已知缺陷不变）；含新增的 `ShardHashCheck` SH-08～SH-13、`MultiMaster3IT`。
- 测试服务器：4 个 Core、2 个 Client、2 个 Server，submit / report 各 3 个主库，`TotalShards=120`、`StreamShardsDefault=12`，PF011（《性能测试部署与执行手册》10.11）：

| 档 | 结果 | submit 主库 CPU | report 主库 CPU |
|---|---|---|---|
| 5000 | 稳定，0 被拒、0 丢 DR | 40 / 40 / 33 | 54 / 54 / 47 |
| 6000 | **稳定**（2 个主库时这档积压增长） | 46 / 46 / 44 | 57 / 56 / 54 |
| 7000 | 积压增长，在营销通道的 `mt:routed` | 54 / 54 / 50 | 60 / 60 / 54 |
| 8000 | 同上 | 60 / 61 / 54 | 72 / 72 / 64 |

3 个主库之间均匀；7000 以上的瓶颈在 Client 处理营销通道的回包（每通道同时最多 20 个，`ClientInboundMaxInFlightPerSsid`），不在 Redis。第 4.2 节估算的 3 个主库约 7000 TPS，Redis 本身还有余量（8000 档 report 主库 72%）。

