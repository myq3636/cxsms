# DB 积压性能测试设计

> 日期：2026-11-17。测试服务器 8.219.93.186，用例 `regression/routetest/cases/PF001_db_backlog`，由 `bin/run_dbbacklog.sh` 运行。

## 1. 要回答的问题

线上发现：DB 的 `wdq`（等 DR）和 `rdq`（DR 重发）里各有几十万行时，整个消息流程变慢。要确认两件事：

1. 有了这么多行以后，MT 和 DR 是否真的变慢、慢在哪一段；
2. 原因是什么。

## 2. 读代码得到的推测（测试来验证）

| 事实 | 位置 |
|---|---|
| 两张表是 **MyISAM**：表级锁，一个 SELECT 执行期间，这张表上的 INSERT / UPDATE / DELETE 都要等 | 测试服务器 `SHOW TABLE STATUS` |
| 索引只有 `ID`、`InMsgID`、`OutMsgID` | `SHOW INDEX` |
| MQM 每 10 秒查 rdq：`WHERE ActionCode != 0 AND now() > NextRetryTime AND O_A2P IN (...) ORDER BY DateIn LIMIT 500`（两条） | `MessageStoreManager.getResendDR`，`MQMTaskConfig` `RDQ.ReSendDRTask.Interval=10` |
| MQM 每 60 秒查 wdq：`WHERE ActionCode != 0 AND DeliveryReport = 1 AND Split < 2 AND ... ORDER BY DateIn LIMIT 50`（两条） | `getExpiredMessage`，`WDQ.ExpiredMessageTask.Interval=60` |
| 这些条件和排序的列都没有索引：表大了以后每次都是全表扫描加排序 | |
| **每条供应商 DR** 都执行一次 `DELETE FROM WDQ WHERE OutMsgID=...`（不管这条 MT 在不在 wdq） | `handleOutDeliveryReportReq` 开头的 `clearMessage(message, WDQ)` |
| INSERT / UPDATE 走异步批量写库（`enqueueAsyncSql`），**DELETE 是同步的**，在处理 DR 的线程上执行 | `clearMessage` → `doDelete` |

推测：MQM 扫一次几十万行的表要几秒，MyISAM 表锁期间 Core 处理 DR 的线程卡在 DELETE 上，DR 回给客户变慢；异步写库线程也被挡住，写库队列积压。

## 3. 怎么测

### 3.1 流量（同一份配置跑两次）

测试工具的压测模式（同内存泄漏测试），50 TPS、6 分钟（前 1 分钟预热不计入），混合：

| 比例 | 路径 |
|---|---|
| 70% | 普通 MT + DR |
| 10% | 主路由通道 submit 失败，改道 |
| 10% | 3 段长短信 |
| 10% | 客户不回 deliver_sm_resp：DR 发送超时进 rdq，MQM 重发 |

每条 MT 记三段延迟：客户提交 → 通道收到（`latMt`）、通道回 DR → 客户收到（`latDr`，2026-12-01 起和另外两段一样只算预热后发出的 MT；预热期间的另记 `latDrWarmup`）、客户提交 → 客户收到 DR（`latFull`），给出 p50 / p95 / p99 / max。

### 3.2 步骤（`bin/run_dbbacklog.sh`）

1. 删掉上次留下的测试行（`MsgID LIKE 'RTBL%'`）；
2. **A**：表里只有现有的数据，跑一次流量；
3. 往 wdq、rdq 各插 50 万行（`bin/dbbacklog_load.sh`）：复制一行现有数据，换掉 id，`ActionCode=1`，`NextRetryTime`、`ExpiryDate` 在 7 天后（MQM 会扫到但不会发出），`OSsID`、`RSsID` 9999（没有这个账户）；对 MQM 的查询做 EXPLAIN，量一次扫描的时间；
4. **B**：同样的流量再跑一次；
5. 删掉插入的行，恢复慢查询日志的设置。

每次流量期间：

- `bin/dbwatch.sh` 每 5 秒采 MySQL：`Questions`、`Slow_queries`、`Table_locks_waited`、正在等锁的语句数、最长的语句，以及等锁或执行超过 1 秒的语句全文；
- 临时打开慢查询日志（`long_query_time=0.2`），结束后按语句形状汇总（次数、总时间、最长）；
- 流量的中间对 3 个 Core 做 `jcmd Thread.print`，统计停在 MySQL 驱动里的线程、在执行哪个方法的 SQL。

### 3.3 判断

`report.txt` 最后一行：B 的 `latFull` 和 `latDr` 的 p95 都不超过 A 的 max(2 倍, +300 ms) 为 `RESULT: PASS`（没有变慢），否则 `RESULT: FAIL`（变慢）。报告同时列出原因的证据：表锁等待次数、B 里最慢的语句、等锁的语句、Core 线程停在哪个 SQL 上、EXPLAIN（`type=ALL` 全表扫描、`Using filesort`）和一次扫描的时间。

## 4. 输出

`cases/PF001_db_backlog/report/{时间}/`：`report.txt`（对比和结论）、`A/`、`B/`（每次的 `summary.txt`、`soak.txt`、`db.csv`、`processlist.log`、`slow.log`、`slow_top.txt`、`threads_*.txt`）、`explain.txt`、`load.txt`、`steps.txt`。每次流量的完整结果（含证据）还在用例的 `result/` 下。

## 5. 结果和原因

### 5.1 2026-11-17 第一次执行（`report/20261117_081329`）

50 TPS、5 分钟测量；B 是 wdq 503207 行、rdq 502385 行（插 50 万行用了 82 秒）。

| | A（现有数据：wdq 3207、rdq 1142） | B（+50 万行） |
|---|---|---|
| 客户提交 → 客户收到 DR，p95 | 706 ms | 719 ms |
| 通道回 DR → 客户收到，p95 | 134 ms | 139 ms |
| MySQL `Table_locks_waited`（测量期间） | 30 | **493** |
| 0.2 秒以上的慢语句 | 0 | **115** |
| 同时等表锁的语句（最多） | 0 | 2 |

**结论：50 TPS、50 万行时，消息流程的延迟没有明显变化（`RESULT: PASS`），但数据库已经出现了锁等待，原因确定如下：**

1. **MQM 的 `ReSendDRTask` 每 10 秒对 rdq 全表扫描两次**：`SELECT * FROM RDQ WHERE ActionCode != 0 AND now() > NextRetryTime AND O_A2P [NOT] IN (...) AND ... < ExpiryDate ORDER BY DateIn LIMIT 500`。EXPLAIN 是 `type=ALL`、`rows=502385`、`Using filesort`，一次约 0.3 秒。慢语句里它占 95 条、共 27 秒。即使没有一条到了重发时间也照样扫。
2. **`ExpiredMessageTask` 每 60 秒对 wdq 全表扫描两次**（同样 `type=ALL`、`Using filesort`，约 0.3 秒，18 条）。
3. **两张表是 MyISAM（表级锁）**：扫描期间，对同一张表的写入要等。看到在等的是 `INSERT INTO RDQ`（异步写库线程写入要重发的 DR）和 `DELETE FROM RDQ WHERE ID=...`（DR 重发成功后的删除）。
4. 原来推测的“每条 DR 的 `DELETE FROM WDQ WHERE OutMsgID=...` 卡住 Core”这次没有出现：这条 DELETE 用 `OutMsgID` 索引（`type=ref`、1 行），wdq 只每 60 秒扫一次；流量中间 3 个 Core 的线程栈里各只有 1 个线程在 MySQL 驱动里。

**为什么线上会变慢**：扫描时间和行数成正比，这里 50 万行约 0.3 秒，每 10 秒 2 次，rdq 大约 6% 的时间被锁着。行数到几百万，或者磁盘、缓存不如测试机（这台机器的数据都在内存缓存里）时，一次扫描几秒，rdq 大部分时间被锁着：
- 异步写库线程卡在 `INSERT INTO RDQ` 上，写库队列（`db.async_sql.queued`）积压，后面所有表的写入都跟着排队；
- DR 重发成功后的 `DELETE FROM RDQ` 是同步的，执行它的线程也会卡住。

整个流程就跟着变慢。

另外，5.5 时 B 轮里 MQM 的 rdq 查询有 20 次因为 JDBC `socketTimeout=10000` 失败（MQM 日志 `Communications link failure`，08:22～08:31）：查询被表锁卡住超过 10 秒，MQM 那一轮就没有取到要重发的 DR。

### 5.2 修改和验证（2026-11-17）

MySQL 从 5.5 升级到 8.0.40，所有队列表改成 InnoDB，并加了索引（《MySQL5.5升级8.0操作手册》）。在 8.0 上重跑 PF001：表锁等待 0 → 0（5.5 是 30 → 493），慢语句 0 → 2（5.5 是 0 → 115），延迟和 A 一样（p95 711 → 717 ms），MQM 的查询没有再超时。

### 5.3 当时建议的修改

| 修改 | 作用 |
|---|---|
| rdq 加索引 `(NextRetryTime)`（或 `(ActionCode, NextRetryTime)`） | `now() > NextRetryTime` 只读到期的行，没有到期的不扫；排序的行数也只有到期的这些 |
| wdq 加索引 `(ExpiryDate)` | `ExpiredMessageTask` 只读这段时间过期的行 |
| wdq、rdq（以及其他队列表）改成 InnoDB | 行级锁：扫描不再挡住写入 |
| 没有到期的行时不扫（例如先 `SELECT 1 ... LIMIT 1` 再取） | 有了索引后自然很快，可以不做 |

加索引、改引擎都是 DB 变更，要先在测试库上量一下建索引的时间（50 万行的 MyISAM 表很快，上千万行要停写），再用 PF001 对比修改前后。
