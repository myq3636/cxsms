---
design_type: feature
created_at: 2026-11-25
---

# 网关性能监控图（设计稿）

## Intent Contract

- intent:
  - 在 Portal 新增两个监控页面，按时间趋势展示网关（newsms）各模块输出的 metrics。
  - **网关性能监控**：系统视角，包括吞吐、失败、Stream 积压、排队与端到端延迟、供应商响应、资源和模块状态。
  - **客户 / 通道监控**：按 ssid 看每个客户的 MT 提交与 DR 下发、每个通道的发送与 DR 回收。
  - 数据由部署在每台网关机器上的采集程序读取各模块的 metrics 日志，推送给 Portal 落库。
  - 页面与接口写法参考现有 `monitor-chart.html` / `monitors-chart.js` 与 `AdminController` 的 `/chart/*` 接口。
- constraints:
  - 网关代码不改，只改配置：log4j2 中每个模块一个 metrics 文件，并打开 `Metrics.Ssid.Enable`。
  - 采集程序只读日志文件，不连网关的 Redis 和数据库，不影响消息处理。
  - 现有 CDR 监控图（数据来自 `backend.monitor.url`）保持不变。
- success_criteria:
  - 系统指标有最近 3 小时、6 小时的分钟级曲线，按客户 / 通道的指标有 5 分钟级曲线。一周、一月、一年分别给出小时级和天级曲线。
  - 同一窗口的读数与 `A2pCtl metrics` 一致。按 ssid 的条数与网关日志逐窗口一致，误差为 0 条。
  - Portal、采集程序或网络中断后，恢复时从日志补齐，不丢不重。补齐的前提是日志还在保留期（7 天）内。
- risk_level: low
  - 只读网关日志，新表独立。
  - 主要成本是网关打开按 ssid 统计后多出的日志量，见 Risks。

## Verification Contract

- verify_steps: 实施后在测试环境（压测机 8.219.93.186）完成网关侧配置（Decisions 2），跑一次 `PF007_4000tps_1h`，同时打开两个页面，按下表核对。设计阶段尚未执行。

| 场景 | 预期结果 |
| --- | --- |
| 压测中每 30 秒对照 `A2pCtl metrics` | 概览表每个模块的 in/s、out/s、dr/s、backlog、lag p95 与 A2pCtl 一致 |
| 4000 TPS 稳定运行 1 小时 | 吞吐图“客户提交 MT”约 4000；客户监控里 rtcs* 各客户 1 小时的 `insubmit.received` 之和，与压测报告的发送条数误差 < 0.1%；通道监控里各通道的 `smpp_sent` 之和与压测报告中通道收到的 submit_sm 数一致 |
| 停掉 Portal 10 分钟再启动 | 采集程序积压的数据在几分钟内补齐，曲线无缺口，条数不重复 |
| 采集程序被 `kill -9` 后重启 | 从上次确认的位置继续读，Portal 按窗口去重，条数不重复 |
| 采集时日志滚动（跨天） | 滚动前的最后几行和滚动后的新文件都被读到，无缺口 |
| 停掉一个 Client 模块 | 约 90 秒后概览表该模块显示“离线”；采集程序心跳正常，因此能和“采集中断”区分 |
| 停掉采集程序 | 该机器所有模块显示“采集中断”（灰色），不显示为模块离线 |
| 人为造成积压（停 Core 1 分钟） | 积压图 `server_to_core` 上涨后回落，排队延迟同步升高；客户监控中受影响客户的 `received_from_stream` 先降后补 |
| 网关产生 `[METRICS-ALERT]` | 告警事件表出现该条，对应图上该时刻有标记 |
| 网关仍是 `Metrics.Format=kv` | 采集程序跳过这些行，每 10 分钟打一条 WARN，统计跳过的行数；页面显示“格式不支持” |
| 选择“周” / “月” / “年” | 返回点数分别约为 168、744、365，接口耗时 < 1 秒 |
| 运行 30 天后 | 各表的行数和大小与 Decisions 7 的估算相符，过期数据已清理 |

## Governance Contract

- approval_gates:
  - 运维确认在每台网关机器上部署采集程序，以及它到 Portal 的 HTTPS 出站访问。
  - 网关维护方确认 log4j2 改动和打开 `Metrics.Ssid.Enable`，先在测试机上量一次日志量（Risks）。
  - 业务方确认两个页面开放给哪些角色。
- ownership:
  - Portal 维护方负责接收接口、表和页面。
  - 网关维护方负责采集程序（网关仓库 `tools/gw-metrics-agent/`），并保证 metrics 名字和日志格式的兼容；改名时同步更新本文 Surface 节的指标目录。
- rollback:
  - 停掉采集程序，或把 `gw.metrics.ingest.enabled` 设为 false。
  - 网关的 `Metrics.Ssid.Enable` 可以热加载改回 false。
  - log4j2 按模块拆文件对网关无副作用，可以保留。
  - 新表可直接 DROP。

## Scope

### 数据来源：网关的 metrics 日志

网关每个模块每个窗口（默认 30 秒）把本窗口的指标输出到 logger `metrics.logger`，每类一行，参见网关 `docs/性能监控指标说明.md` 第 6.1 节：

```
261125 07:41:51,968 [METRICS-TPS] {"module":"coreengine2","node":"0","ts":1795563711827,"window":30,"tps":{"coreengine2.business.core.submit.received_from_stream":492.25,...}}
... [METRICS-SSID]  {"module":"multismppserver1",...,"tps":{"multismppserver1.ssid.8890.insubmit.received":12.50,...}}
... [METRICS-GAUGE] {...,"gauge":{"multismppclient1.redis.stream.core_to_client.xlen":0,...}}
... [METRICS-TIMER] {...,"timer":{"multismppclient1.client.vendor.submit_rtt.81":{"count":3,"avg":231.67,"p50":212.50,"p95":250.85,"p99":250.97,"max":251.00}}}
```

- `[METRICS-TPS]`：计数，数值是本窗口的每秒次数。
- `[METRICS-SSID]`：按客户 / 通道的计数，数值同样是每秒次数，只有打开 `Metrics.Ssid.Enable` 后才输出。
- `[METRICS-GAUGE]`：瞬时值。
- `[METRICS-TIMER]`：耗时，单位毫秒。
- 一行超过约 4KB 时会拆成多行，用 `part` 字段编号。
- 本窗口为 0 的计数不输出。
- 主日志 `{模块}.log` 里还有告警行 `WARN ... [METRICS-ALERT] {json}`，采集程序一并读取，作为图上的告警事件。

### 为什么从日志采集，而不是读 Redis 快照

| | 读 Redis 快照 `metrics:{模块}:{node}` | 读 metrics 日志（本方案） |
| --- | --- | --- |
| 按客户 / 通道的计数 | **没有**，快照不含 `[METRICS-SSID]` | 有 |
| 历史 | 只有最近一个窗口，约 90 秒过期；采集中断期间的数据丢失 | 日志保留 7 天；中断后从断点补齐 |
| 网络 | Portal 要能连网关状态 Redis（生产 Portal 的 `spring.redis` 是本机，与网关不通） | 采集程序向 Portal 推送，只需网关到 Portal 的出站 HTTPS |
| 部署 | 只改 Portal | 每台网关机器多一个采集程序 |

需要按 ssid 监控，只能读日志。读日志时系统级的三类指标也顺带拿到，所以全部指标都从日志采集，Portal 不再连网关 Redis。

### 实现状态（2026-11-25）

| 部分 | 状态 |
| --- | --- |
| 采集程序 | 网关仓库 `tools/gw-metrics-agent` |
| 接收接口、汇总与清理、查询接口、两个页面和下钻弹窗、菜单 | 已实现，见 Surface 节。单元测试 21 项；在 MySQL 8 上用真实窗口验证了接收、汇总、全部查询和清理 |
| 阈值线 | 未做，见 Decisions 9 |
| 上线 | 执行 `db/2026-11-25-gateway-metrics.sql`；按机器配置 `gw.metrics.agents`；用 JDK 8 完整编译并启动一次 Portal |

### 本次包含

- 采集程序 `gw-metrics-agent`（代码在网关仓库，设计见网关 `docs/网关指标采集工具设计.md`）。
- Portal 接收接口。
- 落库与汇总、清理。
- 查询接口。
- 两个页面加一个下钻弹窗。
- 菜单项。
- 网关侧的配置改动说明。

### 本次不含

- 告警通知。网关已经打 `[METRICS-ALERT]` 日志，页面只展示事件和阈值线。
- 客户自助查看自己的数据，需要另做权限，后续再说。
- 多套网关集群：表里预留 `cluster` 字段，先固定 `default`。

### 两种来源都没有、仍看现有 CDR 监控图的

- **DR 成功率**：计数只记“发生了什么动作”，不区分 DR 状态（DELIVRD / UNDELIV …）。`response_received` 也不区分供应商返回的是成功还是错误码。
- **按国家**的量。
- **按客户的耗时**。按通道的耗时有，见 Surface。

## Decisions

### 1. 架构

```
网关机器（每台）                                      Portal
 {模块}_metrics.log ─┐                                 ┌─ POST /api/v1/gw/metrics/ingest（HMAC 签名）
 {模块}.log（告警） ─┼─ gw-metrics-agent ──HTTPS──────►├─ 窗口去重 → 1 分钟 / 5 分钟累加表
                    ┘   （读到哪里记在状态文件）         ├─ 定时汇总 5m / 1h / 1d，定时清理
                                                       └─ /api/v1/admin/chart/gw* 查询 → ECharts 页面
```

### 2. 网关侧配置（只改配置，不改代码）

1. **log4j2：每个模块一个 metrics 文件，正确滚动。** 测试机已于 2026-11-25 改好，见网关《性能监控指标说明》8.3 节；生产按同一份配置改。原来的配置有三个问题：
   - 所有模块写同一个 `log/metricsname.log`。几个 JVM 各自滚动同一个文件，会搬走或覆盖别的模块刚写的行（2026-11-17 实测滚动后只剩 275 字节）。改为 `fileName="$${sys:a2p_home}log/$${sys:module}_metrics.log"`。
   - `filePattern` 没有 `-%i`，同时又按 1 GB 大小滚动，同一天第二次按大小滚动时会覆盖第一次的文件。改为 `${filepath}/$${sys:module}_metrics.log.%d{yyyy-MM-dd}-%i.gz`（`filepath` 是 `log/previous`）。
   - `DefaultRolloverStrategy max` 不会删除以前日期的文件。改为用 `Delete` 清理 7 天前的 `*_metrics.log.*.gz`。
   - 压缩保留。采集程序能直接读 .gz，见 Decisions 3。
   - 新配置已用网关的 log4j 2.24 实测：多次按大小滚动不丢行，7 天清理只删 metrics 文件。
2. **GmmsConfig**，全部可热加载：
   - `Metrics.Enable=true`、`Metrics.Format=json`、`Metrics.PrintGauge=true`，这三项是默认值，确认即可。
   - 新打开 `Metrics.Ssid.Enable=true`。
   - `Metrics.ReportIntervalSeconds` 保持 30。若按 ssid 的日志量太大，可以改成 60（见 Risks）。
3. **告警阈值** `Metrics.Alert.*` 按现场设置。Portal 页面的阈值线读同样的数值（Decisions 9）。

### 3. 采集程序 `gw-metrics-agent`

代码和详细设计都在网关仓库：代码在 `tools/gw-metrics-agent/`，设计见 `docs/网关指标采集工具设计.md`，由网关维护方维护。要点如下：

- **形态**：
  - JDK 17，与网关和网关机器上的 JDK 相同。
  - Spring Boot 3.5 工程，用 Maven（自带 Maven Wrapper）构建成可执行 jar，启动即 `java -jar gw-metrics-agent.jar`，配置在 jar 旁边的 `config/application.yml`。不启 Web 服务器。
  - 打成一个 jar，每台网关机器部署一份，用 systemd 托管：`Nice=10`、`CPUQuota=20%`、`MemoryLimit=300M`，堆 128 MB。
- **只读、拼接、转发，不做计算，也不按指标名过滤**：
  - 跟读 `{模块}_metrics.log`，以及主日志里的 `[METRICS-ALERT]` 行。
  - 按 `(module, node, ts)` 把一个窗口的四类行和 `part` 行拼成一个窗口，原样发给 Portal。
  - 过滤（Surface 节的指标目录）和换算（按 ssid 的每秒次数换算成条数）都在 Portal 的接收接口里做（Decisions 4）。网关改指标名、Portal 改口径，都不用升级采集程序。
- **日志滚动**：
  - 运行中滚动时，旧句柄读完再切换，最多保留 60 秒，避免已删除的文件占住磁盘。
  - 停机期间滚动的，到 `log/previous/` 按文件名找回，.gz 边解压边读。
  - 用 inode 加文件开头的校验值认文件，防止 inode 复用时读错。
- **不丢不重**：
  - Portal 确认收到后，才推进读取位置并原子写入状态文件。任何时刻 `kill -9` 都从安全位置重读，重读的窗口由 Portal 去重。
  - Portal 不可用时退避重试，并暂停读取，日志文件本身就是缓冲，日志保留期 7 天内都能补齐。
- **对网关没有影响**：只读打开、不加锁，Linux 上不阻塞写入和滚动；实时跟读的内容都在页缓存里；补读限速 20 MB/s。分析见网关《网关指标采集工具设计》Decisions 9。

### 4. Portal 接收与落库

- **接口**：`POST /api/v1/gw/metrics/ingest`。
  - 加 `@Pass`，不用登录 token，但必须校验签名：每台机器配一个 `agent.secret`，Portal 配置 `gw.metrics.agents=host1:secret1,host2:secret2`。
  - 签名不对返回 401。`gw.metrics.ingest.enabled=false` 时返回 503，采集程序会重试。
- **过滤与换算**（采集程序原样转发，都在这里做）：
  - 系统指标只保留 Surface 节目录（`GatewayMetricCatalog`）里用到的名字，其余丢弃。
  - 按 ssid 的计数换算成**条数**：`count = round(每秒次数 × window)`。每秒次数保留两位小数，窗口 30 秒时误差不超过 0.15 条，四舍五入后就是准确条数。窗口超过 100 秒时这个保证不成立，接收时检查 `window ≤ 100`，超过就打 WARN，照常累加近似值。
- **窗口去重**（已实现：`GatewayMetricsIngestServiceImpl.recordBatch`，一批一个事务）：
  - 本批的所有窗口用多行 `INSERT IGNORE` 写进 `gw_metric_window(cluster, module, node, ts)`，同时写上本批生成的随机 `token`。
  - 再查出带本批 `token` 的行，这些就是本批新插入的窗口；已经存在的窗口保留原来的 `token`，不会被选中。
  - 只累加新窗口，所以重发、补读、`--replay` 都不会重复计数。两个事务并发插入同一个窗口时，后一个在唯一键上等待，前一个提交后它被忽略，同样只算一次。
  - 同一批里同一个窗口出现多次（一个窗口被拆成几部分发来）时，按一个窗口计数，各部分合并累加。
  - 这张表保留 8 天，比日志保留期长一天。
  - 写入前按主键排序，减少多个采集程序并发写同一行时的死锁；遇到死锁或锁等待超时，接口整批重试最多 2 次，仍失败就返回 503，由采集程序退避后重发。
- **累加**：在同一个事务里 `INSERT ... ON DUPLICATE KEY UPDATE` 进下面几张表，分钟桶按窗口的 `ts - 1` 毫秒所在的分钟划分（ts 是窗口结束时间）。
  - 系统指标进 `gw_metric_1m`，按 `(metric, module, 分钟)` 累加：
    - 计数：累加条数 `sum += 每秒次数 × window`，展示的 TPS = 条数 ÷ 60。模块中途停掉时这一分钟的 TPS 会偏低，这正是实际情况。
    - 瞬时值：`sum`、`n`、`max`，平均值 = sum ÷ n。
    - 耗时：`cnt`（求和）、`avg_sum`（avg × count 之和）、`p50_sum`（p50 × count 之和）、`p95`（取最大）、`p99`（取最大）、`max`（取最大）。
  - 按 ssid 的计数进 `gw_ssid_5m`，按 `(stage, ssid, action, 5 分钟)` 累加条数，不分模块。同一个动作只在一类模块里记，跨模块相加不会重复。
  - 告警事件进 `gw_metric_alert`，唯一键 `(cluster, module, ts, metric)`，重复的忽略。
  - 心跳里的缺口进 `gw_metric_gap`。
  - 心跳更新 `gw_metric_agent`（每台机器一行），完整的心跳 JSON 存在 `heartbeat` 列。
- **乱序和补读**：累加与到达顺序无关，补读时旧数据直接加进对应的桶。被改动的桶记进 `gw_metric_dirty(table, bucket)`，供汇总任务处理。

### 5. 汇总与清理（Portal 定时任务 `GatewayMetricsRollupTask`）

已实现：`GatewayMetricsRollupTask`（web 的 job 包）调用 `GatewayMetricsRollupServiceImpl`。

- **自己的线程**：任务用自己的单线程调度（`gw-metrics-rollup`），不用 `@Scheduled`。Portal 的 `@Scheduled` 任务共用一个线程（见《Portal 访问 MySQL 慢与卡死分析》F5），用它会拖慢别的定时任务。
- **按 dirty 驱动，每 30 秒一轮**：
  - 四个步骤依次执行：`gw_metric_1m` → `gw_metric_5m` → `gw_metric_1h`，`gw_ssid_5m` → `gw_ssid_1h` → `gw_ssid_1d`。
  - 每步每次取 200 个 dirty 桶，算出它们所在的目标桶，在一个事务里重算目标桶，并给下一步标上 dirty；每步每轮最多 20 次。
  - 这里是“重算”而不是“累加”：用 `INSERT ... SELECT ... GROUP BY ... ON DUPLICATE KEY UPDATE` 覆盖，所以重复执行结果不变。
  - 合并规则与 Decisions 4 相同：条数、sum、cnt 相加，max 和 p95 / p99 取最大。
  - 一天从本地时间的 0 点开始。
- **dirty 不会丢**：`gw_metric_dirty.marked` 每次接收或汇总标记时都换一个新值。汇总只在 `marked` 仍是它读到的那个值时，才删掉这条 dirty 记录。汇总期间又有新数据进来，记录会保留到下一轮。
- **几个 Portal 实例**：`gw.metrics.rollup.enabled` 只在一个实例上开启即可。两个都开也不会出错：汇总是重算，清理删的是同样的行。
- **清理**：每天 03:20 以后的第一轮执行，每次删 5000 行，循环到删完为止。保留期都可配置（`gw.metrics.retention.*-days`）：

| 表 | 粒度 | 保留 |
| --- | --- | --- |
| `gw_metric_1m` | 1 分钟 | 3 天 |
| `gw_metric_5m` | 5 分钟 | 35 天 |
| `gw_metric_1h` | 1 小时 | 400 天（“年”按天现算） |
| `gw_ssid_5m` | 5 分钟 | 15 天 |
| `gw_ssid_1h` | 1 小时 | 90 天 |
| `gw_ssid_1d` | 1 天 | 730 天 |
| `gw_metric_window` | 窗口去重 | 8 天 |
| `gw_metric_alert` | 事件 | 90 天 |

### 6. 周期与粒度

沿用现有监控图的周期下拉，再加一个“3h”：

| period | 范围 | 系统指标粒度 | 按 ssid 粒度 |
| --- | --- | --- | --- |
| `3h`（默认，实时） | 最近 3 小时 | 1 分钟（180 点） | 5 分钟（36 点） |
| `6h` | 最近 6 小时 | 1 分钟（360 点） | 5 分钟（72 点） |
| `24h` | 最近 1 天 | 5 分钟（288 点） | 5 分钟（288 点） |
| `w` | 最近 7 天 | 1 小时（168 点） | 1 小时（168 点） |
| `m` | 最近 31 天 | 1 小时（744 点） | 1 天（31 点） |
| `y` | 最近 12 个月 | 1 天（小时表现算） | 1 天 |

按 ssid 的最细粒度定为 5 分钟：客户多时 1 分钟粒度的行数是 5 倍，排查需要更细时看网关的 metrics 日志。

### 7. 表结构（`quicklaunch-persistence`，MyBatis-Plus，库 `liugh`）

**`gw_metric_1m` / `gw_metric_5m` / `gw_metric_1h`**（结构相同）：

| 列 | 类型 | 说明 |
| --- | --- | --- |
| `cluster` | varchar(32) | 先固定 `default` |
| `bucket_time` | datetime | 桶开始时间（北京时间） |
| `module` | varchar(64) | 模块名小写；NodeID 不为 0 时写成 `模块#NodeID` |
| `metric` | varchar(160) | 去掉模块前缀的指标名 |
| `kind` | tinyint | 1 计数、2 瞬时值、3 耗时 |
| `v_sum` | double | 计数：条数；瞬时值：sum；耗时：avg × count 之和 |
| `v_n` | bigint | 计数：覆盖的窗口秒数；瞬时值：样本数；耗时：count 之和 |
| `v_max` | double | 最大值（计数为最大的窗口 TPS） |
| `p50_sum` / `p95` / `p99` | double | 只用于耗时 |

- 主键 `(cluster, metric, module, bucket_time)`，另建索引 `(bucket_time)`。

**`gw_ssid_5m` / `gw_ssid_1h` / `gw_ssid_1d`**：

- 列：`cluster`、`bucket_time`、`stage`（`insubmit` / `outsubmit` / `indr` / `outdr`）、`ssid` int、`action` varchar(48)、`cnt` bigint。
- 主键 `(cluster, stage, ssid, action, bucket_time)`，另建索引 `(cluster, stage, action, bucket_time)`，供 Top N 查询使用。

**其他表**（建表脚本 `db/2026-11-25-gateway-metrics.sql`，全部 InnoDB）：

- `gw_metric_window`：主键 `(cluster, module, node, ts)`，另有 `token`（本批标记）和 `received_at`。
- `gw_metric_gap`：主键 `(cluster, host, file, gap_from)`。
- `gw_metric_alert`：`id`、`ts`、`module`、`alert`、`metric`、`value`、`threshold`、`raw`。
- `gw_metric_agent`：`host`、`last_seen`、`version`、`lag_bytes`、`skipped_kv_lines`。
- `gw_metric_dirty`：主键 `(tbl, bucket_time)`。

**规模估算**（10 个模块；活跃客户 300、活跃通道 200，按 ssid 每个客户约 8 个动作、每个通道约 12 个动作）：

| 表 | 每天行数 | 保留期内 |
| --- | --- | --- |
| `gw_metric_1m` | 约 160 万（含按通道的耗时） | 约 500 万 |
| `gw_metric_5m` / `1h` | 约 32 万 / 2.6 万 | 约 1100 万 / 1100 万 |
| `gw_ssid_5m` | 约 140 万（每 5 分钟约 4800 个键） | 约 2100 万 |
| `gw_ssid_1h` / `1d` | 约 11.5 万 / 4800 | 约 1000 万 / 350 万 |
| `gw_metric_window` | 约 2.9 万 | 约 23 万 |

- 合计约 6–7 GB。
- 活跃客户和通道越多，按 ssid 的行数按比例增长，上线一周后按实际行数再调整保留期。

### 8. 跨模块的数字在查询时计算

- 按 `moduleType` 或 `module` 过滤，模块类型由模块名前缀判断：`multismppserver` / `commonhttpserver` → server，`coreengine` → core，`multismppclient` → client，`commonhttpclient` → httpclient，`msgqueuemonitor` → mqm。
- 计数：`SUM(v_sum) / 桶秒数` 即 TPS。
- 瞬时值：各模块平均值之和，或最大值之和。
- 耗时：avg = `SUM(v_sum) / SUM(v_n)`，p50 = `SUM(p50_sum) / SUM(v_n)`，p95 / p99 / max 取 `MAX`。
- 跨模块、跨时间的 p95 / p99 是**上界近似**，图例旁注明“各模块 p95 的最大值”。

### 9. 模块状态、阈值线、权限

- **模块状态**：取 `gw_metric_window` 里每个模块最后一个窗口的 ts，`age = 现在 - ts`。
  - `age ≤ 2 × window`：正常（绿）。
  - 大于这个值：延迟（黄）。
  - `age > 3 × window`：离线（红）。
  - 该机器的采集程序心跳超过 60 秒没来：所有模块显示“采集中断”（灰），以免把采集问题误判成模块离线。
  - 模块和机器的对应关系来自心跳里列出的文件。
- **阈值线（未做）**：设想由 Portal 配置 `gw.metrics.threshold.*`，取和网关 `Metrics.Alert.*` 一样的值，画成 `markLine`。第一版只用 `markPoint` 在图上标出所选时间内的 `[METRICS-ALERT]` 告警事件，告警事件表里也列出了阈值。
  - 2026-12-09 已做（《网关监控页面优化》第 7 节），没有用 Portal 配置：采集程序从网关的 GmmsConfig 读 `Metrics.Alert.*`，放进本机窗口（`alert.*`），图上画成红色虚线，几台机器取最高的。另有固定的 90% 参考线。
- **权限与菜单**：
  - 查询接口放在新 `GatewayMetricsController`（`@RestController`、`@RequestMapping("/admin")`），需要登录。
  - 菜单开放给与“系统cdr文件积压”相同的角色，即 `desktop.js` 里 `userType` 为 1、2、5 的菜单。`userType` 就是登录时返回的 `AdminInfo.role`。
  - 接口按 `gw.metrics.roles`（默认 `1,2,5`）检查当前用户的 role，不在其中就返回“无权查看网关监控”。
  - 菜单名“网关性能监控”“客户/通道监控”，放在这几处“系统cdr文件积压”的后面。

## Surface

### 页面一：网关性能监控（`monitor-chart-gateway.html`）

- **筛选**：
  - 模块类型、模块、周期。
  - 耗时统计：p95（默认）/ p99 / avg / max。
  - 自动刷新：周期为 3h / 6h 时每 30 秒刷新一次，默认勾选。刷新时保留各图的缩放范围和图例选择（2026-12-09，《网关监控页面优化》）。
- **布局**与 `monitor-chart.html` 相同：每行两张图，高 500px，图上可以缩放、保存图片。

以下指标名都省略模块前缀 `{m}.`。“合计”按 Decisions 8 计算。

#### 1. 模块概览表

| 列 | 含义 | 来源 |
| --- | --- | --- |
| 模块 / 机器 / 状态 | 状态规则见 Decisions 9 | 窗口 ts、agent 心跳 |
| in/s | 收到的量：Server 收到的 MT，加上 Client 收到的供应商 DR | `business.*.received` |
| out/s | 发给供应商的 MT | `business.client.submit.smpp_sent` + `http_sent` |
| dr/s | 发给客户的 DR | `business.*.sent_to_customer` |
| backlog | 本模块负责的 Stream 的积压条数 | `redis.stream.*.xlen` 之和 |
| lag p95 / rtt p95 / e2e p95 | 最大的排队延迟 / 最大的供应商响应 / MT 端到端 | 同 `A2pCtl metrics` |
| 最后数据 | 最后一个窗口的时间 | |

2026-12-09 起（《网关监控页面优化》第 2 项）：模块“正常”时，最近 7 天出现过的计数列这一分钟没有值显示 0，耗时列显示“无样本”（接口返回 `idle`）；不适用的列仍是 `-`。

这张表用来一眼确认“所有模块都在跑、数据都在进来”。

#### 2. 吞吐（TPS）

| 曲线 | 来源 | 含义 |
| --- | --- | --- |
| 客户提交 MT | `business.server.submit.received` | Server 收到的客户 MT |
| 进入网关 | `business.server.submit.accepted_to_redis` | 已写进 Redis、已回客户成功的 MT |
| 路由成功 | `business.core.submit.routing_success` | Core 路由成功 |
| 发给供应商 | `business.client.submit.smpp_sent` + `http_sent` | 已发给供应商 |
| 供应商 DR | `business.client.dr.received` | 供应商回来的 DR |
| 发给客户 DR | `business.server.dr.sent_to_customer` + `business.client.dr.sent_to_customer` | 已发给客户的 DR，后者是 HTTP 客户 |

**怎么看**：
- 稳定时这几条曲线应基本重合。
- “进入网关”低于“客户提交”：有拒绝，看失败图。
- “发给供应商”持续低于“路由成功”：Client 或供应商跟不上，看流控图和积压图。
- “发给客户 DR”持续低于“供应商 DR”：DR 处理或下发跟不上。
- DR 曲线比 MT 曲线晚一段时间，晚多少取决于供应商回 DR 的速度。

#### 3. 失败（TPS，右轴为比例 %）

| 曲线 | 来源 | 正常值 |
| --- | --- | --- |
| 入口拒绝 / 拒绝率 | `business.server.submit.rejected_before_redis`，比例 = ÷ `received` | 低；限流、校验失败、Redis 写失败都算在这里 |
| 路由失败 / 失败率 | `business.core.submit.routing_failed`，比例 = ÷ `core.submit.received_from_stream` | 低；没有路由、余额不足等 |
| 发送失败 | `business.client.submit.failed_before_response` | 接近 0；会话断开、发送异常 |
| DR 发客户失败 | `business.server.dr.failed_to_customer` + `business.client.dr.failed_to_customer` | 接近 0；客户断开时升高，这些 DR 会走 RDQ 重试 |
| Stream 异常 | `stream.out.*.write_fail` + `stream.in.*.ack_fail` + `stream.in.*.dead_letter` | **应为 0**，不为 0 说明 Redis 异常或有坏数据 |
| 消费失败 | `consumer.process.*.fail` | 接近 0，失败的条目会被重新认领重试 |

阈值线：消费失败比例 `consumerFailRatio`。

#### 4. 流控（次数/秒，右轴为等待时间 ms）

| 曲线 | 来源 | 含义 |
| --- | --- | --- |
| 发送窗口满 | `business.client.submit.window_full` | Client 因为供应商窗口满推迟发送 |
| DR 窗口满 | `business.server.dr.window_full` | 客户的窗口满，Server 推迟发 DR |
| 推迟等待 p95 | `defer.wait.{消费者}.{原因}` | 被推迟的那批等了多久，原因有 `window_full`、`throttled`、`bind_throttled`、`other` |

- 这些是**推迟次数**：同一条消息每推迟一次记一次，不能当作消息条数。
- 偶尔出现是正常的；持续很高，说明供应商或客户的响应慢，或者窗口配置太小。

#### 5. Stream 积压（条数，画最大值）

- 每个流向一条曲线，来源 `redis.stream.{流向}.xlen`。曲线名用中文：

| 流向 | 显示名 | 谁读 |
| --- | --- | --- |
| `server_to_core` | Server→Core（MT） | Core |
| `core_to_client` | Core→Client（MT） | Client |
| `core_to_http_submit` / `core_to_http_dr` | Core→HTTP（MT / DR） | HTTP Client |
| `result_to_core` | 发送结果→Core | Core |
| `client_to_core` | 供应商 DR→Core | Core |
| `core_to_server` | Core→Server（DR） | Server |
| `mqm_to_core_submit` / `mqm_to_core_report` | MQM 重试→Core | Core |
| `outbound_http` | HTTP 外发任务 | HTTP 外发 |

- **怎么看**：正常时在几百到几千之间波动，持续上涨说明读这个流向的模块跟不上，例如 5000 TPS 压测时的 `server_to_core`、`client_to_core`。
- 这个值由网关 `RedisStreamMonitor` 每 60 秒检查一次，所以看不到一分钟以内的变化。

#### 6. 待确认（条数）

- 每个流向一条曲线，来源 `redis.stream.{流向}.pending`，即已读但还没确认的条数。
- 持续很高，说明处理卡住了，或者消费者挂了。
- 另外看 `redis.stream.*.doorbell_missing`，即有数据但没有门铃、不会有人读的 Stream 数。它应为 0，不为 0 时整张图标红，并提示去看网关的 `[STREAM-BACKLOG]` 日志。

#### 7. 排队延迟（ms，默认 p95）

- 每个流向一条曲线，来源 `stream.lag.{流向}`：从条目写进 Stream 到被读到的时间。
- 正常是几毫秒到几十毫秒。升高时对照同一流向的积压图：积压也在涨，说明下游慢；积压不涨，说明下游被限速或者在批量读。
- 阈值线：`streamLagMs`。

#### 8. 端到端（ms）

| 曲线 | 来源 | 含义 |
| --- | --- | --- |
| MT avg / p95 / p99 | `e2e.submit` | Server 收到 MT → Client 发出 submit_sm，网关内部花的时间 |
| DR avg / p95 / p99 | `e2e.dr` | Client 收到供应商 DR（假 DR 从生成时算）→ 客户回 deliver_sm_resp |

- **怎么看**：MT 端到端升高，而供应商响应没有升高，说明时间耗在网关里，按排队延迟、处理耗时逐段排查。
- HTTP 客户的 DR 不计入 `e2e.dr`。

#### 9. 供应商响应（ms，默认 p95）

- 每个通道一条曲线，来源 `client.vendor.submit_rtt.{rssid}`：submit_sm 发出 → 收到 submit_sm_resp。
- 默认显示样本数最多的前 10 个通道，可以按“通道”筛选。通道名取自现有 `/admin/customer/list` 的 `dc`。
- 某个通道单独升高，说明这个供应商慢，往往伴随该通道的“发送窗口满”。
- HTTP 通道不统计这一项。
- 阈值线：`vendorRttMs`。

#### 10. 供应商回 DR 延迟（ms，p50 / p95）

- 每个通道一条曲线，来源 `core.vendor.dr_latency.{rssid}`：供应商接收 MT（submit_sm_resp 成功）→ Core 匹配到最终 DR。
- 用来比较各通道回 DR 的速度。`max` 可能有几小时（晚回的 DR），所以默认不画 max。

#### 11. 处理耗时（ms，p95）

- 每个消费者一条曲线，来源 `consumer.{消费者}`：处理一条消息的时间。

| 消费者 | 模块 | 处理什么 |
| --- | --- | --- |
| `mt` | Core | Server 来的 MT（路由） |
| `mqm` | Core | MQM 重试的 MT 和 DR |
| `result` | Core | Client 回来的发送结果、Server 回来的 DR 结果 |
| `inbound_dr` | Core | 供应商 DR |
| `client_out` | Client | 发给供应商的 MT |
| `server_dr` | Server | 发给客户的 DR |
| `http_submit` / `http_dr` | HTTP Client | HTTP 外发 MT、HTTP 推送 DR |

- 某个消费者的耗时升高，就是这一段变慢了。

#### 12. Redis / DB 操作（ms，p95）

| 曲线 | 来源 | 含义 |
| --- | --- | --- |
| Redis 写 / Lua / 读 | `redis.op.xadd`、`redis.op.lua`、`redis.op.read` | 一次 Stream 写、一次写结果并确认、一次批量读 |
| DB 操作 | `db.op.insert` / `update` / `delete` / `select` / `batch` | 一次 SQL，包括取连接的时间 |

- Redis 操作耗时普遍升高：Redis 的 CPU 接近满载或者网络慢。5000 TPS 压测时 4 个 Redis 主都在 91%–98%。
- DB 操作的 p99 升高：对照资源图里的 DB 等待连接数。

#### 13. 资源

| 曲线 | 来源 | 怎么看 |
| --- | --- | --- |
| DB 等连接 | `db.pool.*.waiting` | > 0 说明连接不够或 SQL 慢，阈值线 `dbPoolWaiting` |
| DB 活跃连接 | `db.pool.*.active` | 对照连接池上限 `db.pool.*.max` |
| 异步 SQL 排队 | `db.async_sql.queued` | 持续上涨说明 DB 写不过来 |
| 线程池排队 | `consumer.*.pool.queued` | 持续不为 0 说明消费线程不够 |
| 等供应商响应 | `smpp.pending.submit.pending` | 接近窗口总和说明供应商慢 |
| 等客户响应 | `smpp.pending.dr.pending` | 客户回 deliver_sm_resp 慢 |
| JVM 线程数（按模块，右轴“线程数”） | `jvm.thread.count` | 一直上涨说明线程泄漏 |

2026-12-09 新增（《网关监控页面优化》第 3、4 项）：

- 面板 `jvm`（堆使用率 `jvm.heap.used_pct`、进程 CPU `jvm.cpu.process_pct`，按模块）、`gc`（`jvm.gc.time_ms`、`jvm.gc.count`，每个窗口的值，按模块），网关 `MetricsReporter` 输出。
- 面板 `host`（`host.*.used_pct`、`host.load.1m`）、`redisMem`（`redis.mem.*.used_mb`），来自采集程序的本机窗口（模块 `host`，节点为采集程序的主机名），按“机器 + 项”各一条线（`Mode.MODULE_EACH`），不受模块筛选影响。
- 概览：`host` 模块不进模块列表；采集程序那一行带本机最近一分钟的 CPU、内存、最满的磁盘；`gw.metrics.agents` 里配了、从没收到过数据的机器显示“未接入”。
| 假 DR 计时中 | `fakedr.timeout.timing` | 配了 `SMSOptionFakeDRTimeoutSec` 的客户中，还在等 DR 的 MT 数 |

#### 14. 告警事件

- 一张表，列出所选时间范围内的 `[METRICS-ALERT]`：时间、模块、告警类型（`stream_lag` / `vendor_rtt` / `db_pool_waiting` / `consumer_fail_ratio`）、指标、数值、阈值。
- 各图在对应时间点用 `markPoint` 标出。

#### 下钻

- 点击任意图上的一个点，弹出 `monitor-chart-gateway-sub.html`，写法同现有 `monitor-chart-country-sub.html`：用 `localStorage` 传入面板、时间和粒度。
- 弹窗显示该时刻按模块拆开的表格和柱状图，用来定位是哪个模块出了问题。

### 页面二：客户 / 通道监控（`monitor-chart-gateway-ssid.html`）

- **筛选**：
  - 视角：客户 / 通道。
  - 客户（ossid）或通道（rssid）的下拉列表，沿用 `/admin/customer/list` 的 `customer` 和 `dc`；不选时显示 Top N。
  - 周期；Top N（默认 10）。
- **数据来源**：网关 `[METRICS-SSID]` 的计数，单位是**条**（每个桶内的条数）。图上也可以切换成“条/秒”，即条数 ÷ 桶秒数。

#### 按 ssid 的阶段和动作

| 阶段 | 按谁 | 动作（在哪个模块记） |
| --- | --- | --- |
| `insubmit`（客户提交 MT） | 客户 ossid | `received`（Server，SMPP / HTTP 收到），`accepted_to_redis`（Server，已写进 Redis、已回成功），`rejected_before_redis`（Server，拒绝），`received_from_stream`（Core 读到），`routing_failed`（Core 路由失败） |
| `outsubmit`（发往通道的 MT） | 通道 rssid | `routed_to_redis`（Core 路由后写给 Client；MO 写给 Server 的也记在这里），`routing_failed`（路由之后写流失败），`received_from_stream`（Client 读到），`smpp_sent` / `http_sent`（已发给供应商），`window_full`（窗口满推迟，次数），`bind_throttled`（bind 限速推迟，次数），`failed_before_response`（没拿到响应就失败），`response_received`（收到供应商响应，**不区分成功失败**），`result_written`（结果写回 Core），`processed`（Core 处理完结果） |
| `indr`（供应商回来的 DR） | 通道 rssid | `received`（Client 收到；HTTP 供应商推到 HTTP Server 的也算），`written_to_redis`（写给 Core），`rejected_before_redis`（HTTP Server 拒绝），`processed`（Core 处理完） |
| `outdr`（发给客户的 DR） | 客户 ossid | `routed_to_redis`（Core 写进客户的 DR 流），`routing_failed`（Core 写失败，转 DB 备份重试），`sent_to_customer`（Server / HTTP Client 已发给客户），`failed_to_customer`（发送失败），`window_full`（客户窗口满推迟，次数），`received_from_stream` / `result_written`（HTTP 客户推送：读到、结果写回），`processed`（Core 处理完客户的回执） |

#### 客户视角的图

**1. 客户 MT 漏斗（条）**

- 曲线：`insubmit.received` → `accepted_to_redis` → `received_from_stream`，再加 `rejected_before_redis`、`routing_failed`。
- **怎么看**：
  - `received` 与 `accepted_to_redis` 之间的差就是拒绝量，应等于 `rejected_before_redis`。
  - `accepted_to_redis` 与 `received_from_stream` 的差是 Core 前面的排队，短时间有差，之后会追上。
  - `routing_failed` 不为 0 时，检查该客户的路由或余额。

**2. 客户拒绝率、路由失败率（%）**

- 拒绝率 = `rejected_before_redis` ÷ `received`。
- 路由失败率 = `routing_failed` ÷ `received_from_stream`。
- 用来发现某个客户突然被大量拒绝，例如被限流、发送方被拦截、内容校验失败。具体原因看网关日志。

**3. 客户 DR 下发（条）**

- 曲线：`outdr.routed_to_redis`（为该客户生成的 DR）、`sent_to_customer`、`failed_to_customer`、`routing_failed`。
- **怎么看**：
  - 正常时 `sent_to_customer` 跟住 `routed_to_redis`。
  - `failed_to_customer` 升高，通常是客户断开连接，这些 DR 会走 RDQ 重试，客户重新连上后补发。
  - `routing_failed` 不为 0，说明 DR 写 Redis 失败，已转 DB 备份。

**4. 客户 DR 窗口满（次数）**

- 曲线：`outdr.window_full`。
- 持续出现，说明这个客户回 deliver_sm_resp 慢，或者窗口配置小；可以对照系统页的“等客户响应”。

**5. Top N 客户**

- 两张图：按 `insubmit.received` 取前 N 个客户的堆叠面积图，以及按 `rejected_before_redis` 取前 N 个客户的柱状图。
- 用来看量最大的客户和被拒最多的客户。点击某个客户，切换到它的单客户视图。

#### 通道视角的图

**6. 通道 MT 漏斗（条）**

- 曲线：`outsubmit.routed_to_redis` → `received_from_stream` → `smpp_sent` + `http_sent` → `response_received`，再加 `failed_before_response`。
- **怎么看**：
  - `routed_to_redis` 与 `received_from_stream` 的差是 Client 前面的排队。
  - `received_from_stream` 与 `smpp_sent` 的差，是被窗口或限速推迟的部分，会在之后发出。
  - `smpp_sent` 与 `response_received` 的差，是还在等供应商响应的部分。
  - `failed_before_response` 升高，通常是通道连接断开。

**7. 通道流控（次数）**

- 曲线：`outsubmit.window_full`、`outsubmit.bind_throttled`。
- `window_full` 高：供应商响应慢或窗口小，对照下面的供应商响应图。
- `bind_throttled` 高：受 `SMSOptionOutgoingThrottlingNumPerBind` 的 bind 限速，属于配置预期内的推迟。

**8. 通道 DR 回收（条，右轴为 DR 回收比 %）**

- 曲线：`indr.received`、`indr.processed`。
- DR 回收比 = `indr.received` ÷ `smpp_sent + http_sent`。
- DR 晚于 MT 回来，所以短周期的回收比会偏低或偏高，看一天或一周的值更准。
- 回收比长期明显低于 100%，说明供应商漏回 DR。配了 `SMSOptionFakeDRTimeoutSec` 的客户会由假 DR 补上，这部分不计入 `indr`。

**9. 通道响应和回 DR 延迟（ms）**

- 选中通道的 `client.vendor.submit_rtt.{rssid}` 和 `core.vendor.dr_latency.{rssid}`，与系统页的 9、10 相同，只显示这一个通道。

**10. Top N 通道**

- 按 `smpp_sent + http_sent` 取前 N 个通道的堆叠面积图，以及按 `failed_before_response` 和 `window_full` 取前 N 个的柱状图。

### 接口

前缀 `/api/v1/admin`，写法与现有 `/chart/monitorSubmit` 相同，用 `ResponseHelper.buildSuccessfulResponseModel` 返回。时间轴 `timeList` 用现有图的显示格式：分钟 `yy-MM-dd HH:mm`，小时 `yy-MM-dd HH`，天 `yy-MM-dd`。

| 方法 | 路径 | 参数 | 返回 |
| --- | --- | --- | --- |
| GET | `/chart/gwMetrics/overview` | 无 | `{now, agents:[{host, lastSeen, lagBytes}], modules:[{module, host, age, status, inTps, outTps, drTps, backlog, lagP95, rttP95, e2eP95, lastTime}]}` |
| GET | `/chart/gwMetrics/series` | `panel`（throughput / failure / flow / backlog / pending / lag / e2e / vendorRtt / vendorDr / consumer / redisOp / dbOp / resource），`period`，`moduleType`，`module`，`rssid`，`stat` | `{panel, unit, granularity, timeList, series:[{name, yAxis, data}], threshold, alerts:[{time, alert, metric, value}]}`；没有数据的点为 `null`；计数类曲线在所选模块有上报的时间点补 0；页面把 `null` 画成 0（2026-12-09，《网关监控页面优化》第 1 项）。`period` 还可以是 `yyyyMMddHHmm-yyyyMMddHHmm`（自定义），加后缀 `~1d` / `~7d` 往前移（对比），见《网关监控页面优化》第 9 节 |
| GET | `/chart/gwMetrics/detail` | `panel`，`time`（`yyyyMMddHHmm`），`granularity` | 该时间点按模块拆开：`[{module, 曲线名: 值...}]` |
| GET | `/chart/gwMetrics/alerts` | `period`，`module` | 告警事件列表 |
| GET | `/chart/gwMetrics/modules` | 无 | 最近 7 天出现过的模块及其类型，供下拉框使用 |
| GET | `/chart/gwSsid/series` | `view`（customer / channel），`panel`（funnel / ratio / dr / drWindow / flow / drReturn / latency），`ssid`，`period`，`unit`（count / tps） | 同 `/series` 的格式 |
| GET | `/chart/gwSsid/top` | `view`，`stage`，`action`，`period`，`n` | `{timeList, series:[{name: 客户或通道名, ssid, data}], total:[{ssid, name, cnt}]}` |
| POST | `/api/v1/gw/metrics/ingest` | 采集程序的批次（签名） | `{accepted, duplicated}` |

- 服务层：`IGatewayMetricsService` / `GatewayMetricsServiceImpl`、`GatewayMetricsIngestService`（`quicklaunch-service`）。
- 持久层：`GwMetricMapper`、`GwSsidMapper` 加 XML。同一结构的几张表共用一个 mapper，表名作为参数传入，只允许几个固定值。
- 指标目录：Java 类 `GatewayMetricCatalog`，按面板列出曲线名、匹配规则、种类和取哪个统计值。接收时的过滤、查询和页面图例都用它，增加曲线只改这一处；采集程序不依赖它。

### 前端写法

- 两个页面的依赖与 `monitor-chart.html` 相同：layui、jQuery、`echarts.min.js`、`walden` 主题。
- 只写一个通用的渲染函数 `renderPanel(domId, title, resp)`：标题、`tooltip: axis`、图例、`dataZoom` 滑块、保存图片、折线（`smooth`），option 和现有 `monitorSubmit` 相同。比例曲线放第二个 y 轴，阈值用 `markLine`，告警用 `markPoint`。Top N 图使用 `stack` 堆叠面积，或者柱状图。
- 每张图单独请求，互不阻塞。

## Risks & Open Questions

- **按 ssid 的日志量（最大的不确定项）**：
  - 打开 `Metrics.Ssid.Enable` 后，每个模块每个窗口多一行或多行 `[METRICS-SSID]`，只输出本窗口有量的键。
  - 粗算每个键约 70 字节。一个 Server 有 300 个活跃客户、每个约 6 个动作时，一个窗口约 130 KB，每天约 360 MB；Client 和 Core 的量相近。
  - 上线前先在测试机上用 `PF007_4000tps_1h` 实测一次：每个模块每天的 metrics 日志大小、`Metrics.Ssid.Enable` 打开前后的 CPU。
  - 太大时有三种办法：
    1. 把 `Metrics.ReportIntervalSeconds` 调到 60，行数减半，条数换算仍然准确。
    2. 缩短 metrics 日志的保留期。
    3. 网关侧加一个只统计部分 ssid 的开关，这需要改代码，本次不做。
- **磁盘**：
  - metrics 日志和 CDR 在同一块盘上（测试机是 `/mnt`）。
  - 2026-11-25 压测时这块盘被 CDR 写满，触发了磁盘保护。
  - 采集程序本身不写大文件，但打开按 ssid 统计后，metrics 日志多出来的量要计入磁盘规划。
- **指标名兼容**：
  - 名字由网关定义（`MetricsNames`），网关改名时必须同步更新 `GatewayMetricCatalog`。
  - 建议在网关的《性能监控指标说明》里注明 Portal 依赖这份目录。
- **日志格式依赖**：
  - 采集程序依赖 `[METRICS-*]` 标签和 JSON 格式，以及 log4j2 的 `%m` 原样输出。
  - 网关改日志 pattern 不影响采集，只要指标行是“标签 + 空格 + JSON”的形式。
- **积压的刷新频率**：`redis.stream.*` 每 60 秒更新一次，看不到一分钟内的抖动。
- **分位数是近似值**：跨模块、跨时间的 p95 / p99 取最大值，只适合看趋势和定位问题。如需精确值，要网关在日志里多输出区间次数，这是网关的小改动，是否要做待定。
- **成功率不在这里**：按客户、按通道的 DR 成功率和提交成功率仍看 CDR 监控图。在两个页面的顶部加链接，方便跳转。
- **多台网关机器**：
  - 每台机器一个采集程序、一个密钥。新增机器时在 Portal 的 `gw.metrics.agents` 里加一项。
  - 同一个模块名出现在两台机器上（不应该发生）时，按 `模块#NodeID` 区分。如果 NodeID 也相同，数据会合并，采集程序在心跳里报告冲突。
