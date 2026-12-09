---
design_type: analysis
created_at: 2026-11-25
---

# Portal 访问 MySQL 慢与卡死分析

## Intent Contract

- intent: 找出两个问题的原因：一是数据多时查询很慢，尤其是“成功率统计”页（按客户和状态统计 CDR）；二是系统变慢时容易“死机”（页面全部打不开）。给出按优先级排列的优化方案。
- constraints:
  - 本次只读代码、只做分析，代码和配置都没有改。
  - 生产库的实际表结构、行数和执行计划还没有看到，要按 Verification Contract 补充确认。
- success_criteria:
  - 每个结论都能对应到具体的代码位置。
  - 优化方案分为“不改代码”“改 SQL”“改结构”三档，每一档都能单独上线、单独回滚。
- risk_level: 分析阶段为 low；涉及的改动以 medium 为主，因为要改表引擎和索引。

## Verification Contract

- verify_steps:
  - 先在生产上执行下表的检查，确认或修正第 Findings 节的判断。
  - 再按第 Recommendations 节逐项改，每项改完对比改动前后的耗时。
  - 设计阶段这些都还没有执行。

| 检查 | 方法 | 预期（支持本文判断） |
| --- | --- | --- |
| `cdr` 的引擎和索引 | `SHOW CREATE TABLE cdr;` | `ENGINE=MyISAM`，除 `PRIMARY KEY (ID)` 外没有索引 |
| `cdr` 的规模 | `SHOW TABLE STATUS LIKE 'cdr';` | 行数在百万级以上（每小时的删除只保留约 1–2 小时） |
| 统计 SQL 的执行计划 | `EXPLAIN` 第 F1 条的两条 SQL | `type=ALL`（全表扫描），`Extra` 有 `Using temporary; Using filesort` |
| 变慢或卡住时数据库在等什么 | `SHOW FULL PROCESSLIST;` | 有很多 `Waiting for table level lock` 或 `Locked`；有一条长时间运行的 `DELETE FROM cdr` 或 `group by` 统计 |
| 卡住时 Portal 的线程在等什么 | `jstack <pid>` | 大量线程停在 `DruidDataSource.getConnection`（等连接）、`com.mysql.jdbc` 的 socket 读，或 `PoolingHttpClientConnectionManager`（等外部监控服务） |
| 最慢、执行最多的 SQL | Druid 监控页 `/api/v1/druid/`（`DruidConfig` 已注册 `StatViewServlet`，`filters=stat`） | 第 F1 条的统计 SQL、`/user/infoList` 的分页 SQL，以及每小时的 `DELETE` 排在前面 |
| 每小时的删除要多久 | 慢查询日志，或者每小时第 1 分钟执行一次 `PROCESSLIST` | 执行时间随行数线性增长，执行期间其他读写 `cdr` 的语句都处于等锁状态 |

## Governance Contract

- approval_gates:
  - 改表引擎、加索引要选在低峰期，并预估耗时。大表 `ALTER` 会锁表或复制表，由 DBA 确认方式（`ALTER TABLE ... ENGINE=InnoDB` 或 pt-online-schema-change）。
  - 往 `cdr` 写入的程序不在 Portal 里（Portal 只读它、删它）。改引擎前要和这个写入方确认，它没有依赖 MyISAM 的特性（例如 `INSERT DELAYED`）。
- ownership:
  - Portal 维护方负责 SQL、建表语句、连接池、超时和定时任务。
  - DBA 负责表结构变更和慢查询日志。
- rollback:
  - 索引可以直接 `DROP INDEX`。
  - 引擎可以转回 MyISAM。
  - SQL 改写和超时配置随 Portal 版本回滚。

## Scope

| 范围 | 内容 |
| --- | --- |
| 页面 | “成功率统计”（`version-control.html` → `GET /admin/version/querylist`）；“消息状态管理”的 CDR 列表（`user-list.html` → `GET /admin/user/infoList`）；监控图（`monitor-chart*.html` → `/admin/chart/*`） |
| 代码 | `CdrMapper.xml`、`SmsCdrInfoMapper.xml`、`CdrServiceImpl`、`BackupCdrTask`、`DruidConfig` 与 `application-prod.properties` 的数据源配置、`HttpUtil`、`AsycTaskExecutorConfig`、`RecordLogAspect`、`MailServiceImpl` |
| 不在本次 | 写入 `cdr` 的程序（Portal 之外）；MySQL 服务器本身的参数（`key_buffer_size`、`innodb_buffer_pool_size` 等），表结构定下来后再调 |

## Findings

### F1. “成功率统计”页每次都全表扫描 `cdr`

`/version/querylist` → `CdrServiceImpl.groupByOSSIDAndStatus()`，每次打开页面执行两条 SQL（`CdrMapper.xml`）：

```sql
-- groupByOSSIDAndStatus
select count(cdr.ID) as count, cdr.StatusCode, cdr.OSsID as ssid from cdr
 where (cdr.TimeMark between date_sub(now(), INTERVAL 540 MINUTE) AND now())
   and cdr.CDRType in ('IN_SUBMIT', 'IN_DELI_REP') group by cdr.OSSID, cdr.StatusCode
-- groupByRSSIDAndStatus
select count(cdr.ID) as count, cdr.StatusCode, cdr.RSsID as ssid from cdr
 where (from_unixtime(cdr.CDRTime/1000) between date_sub(now(), INTERVAL 60 MINUTE) AND now())
   and cdr.CDRType in ('OUT_SUBMIT', 'OUT_DELI_REP') group by cdr.RSSID, cdr.StatusCode
```

- **没有可用的索引**：`CdrMapper.xml` 的 `createNewTable` 建出的 `cdr` 只有 `PRIMARY KEY (ID)`。`TimeMark`、`CDRTime`、`CDRType`、`OSsID`、`RSsID`、`StatusCode` 上都没有索引，两条 SQL 都要扫全表，再用临时表分组。
- **第二条对列套了函数**：`from_unixtime(cdr.CDRTime/1000)` 即使有索引也用不上。
- **不缓存，不预汇总**：每打开一次页面、每个用户，都重新扫一遍原始 CDR。

### F2. 其他查询同样用不上索引

| 位置 | 写法 | 问题 |
| --- | --- | --- |
| `CdrMapper.xml` `selectPageByConditionCdr`（`/user/infoList` 的 CDR 列表） | `UNIX_TIMESTAMP(c.TimeMark)*1000 between ...`，`ORDER BY c.TimeMark` | 函数套在列上；分页还要先做一次 `count`，相当于再扫一遍；排序是 filesort |
| `CdrMapper.xml` `groupByCodesBetweenTimeStamp` | `UNIX_TIMESTAMP(cdr.TimeMark)*1000 between ...` | 同上 |
| `CdrMapper.xml` `selectCodes`（状态下拉框） | `select StatusCode from cdr group by StatusCode` | 全表扫描，`StatusCode` 上没有索引 |
| `CdrMapper.xml` `groupByRSSIDAndStatusPreHour` | `from_unixtime(cdr.CDRTime/1000)` | 同 F1 |
| `SmsCdrInfoMapper.xml` 的两条分页查询 | `UNIX_TIMESTAMP(c.timemark)*1000 between ...` | 函数套在列上；`sms_cdr_info` 的建表语句也只有主键（InnoDB） |

### F3. `cdr` 是 MyISAM：查询和写入互相挡住

- `createNewTable` 建的是 `ENGINE=MyISAM`。MyISAM 只有表级锁：一条长查询持有读锁时，写入要等；一条写入（或删除）持有写锁时，所有查询都要等。而且写锁请求排在前面以后，后来的读请求也要排在它后面。
- F1 和 F2 的全表扫描时间越长，持锁时间就越长，等待会层层放大。

### F4. 每小时一次全表删除，期间锁住整张表

`BackupCdrTask.backupCDRJOB`（`@Scheduled(cron="4 1 0/1 * * ?")`，每小时第 1 分 4 秒）执行：

```java
cdrService.delete(new EntityWrapper<Cdr>().and("CDRTime<"+effectiveEndTime));   // 一小时前
```

- 实际执行的就是 `DELETE FROM cdr WHERE CDRTime < ?`。`CDRTime` 上没有索引，要扫全表。MyISAM 删除期间整张表处于写锁，所有读 `cdr` 的页面和写入 `cdr` 的程序都会被挡住。
- 它只保留约 1–2 小时的数据，而 F1 的第一条 SQL 统计的是 540 分钟（9 小时）。窗口和保留期对不上，要和业务确认这个页面实际想看多长时间的数据。
- 同一个类里的 `backupCDR()`（删除 `cdr_bak`、把 `cdr` 改名为 `cdr_bak`、再用 `createNewTable` 新建 `cdr`）现在没有地方调用。但如果以后再启用，或者表本来就是这样建出来的，新表都会是 MyISAM、没有索引。所以改表时建表语句也必须一起改。

### F5. 慢了之后为什么会“死机”：连接池、请求线程、外部调用逐层耗尽

| 层 | 现状 | 后果 |
| --- | --- | --- |
| 数据库连接池（Druid） | `maxActive=20`，`maxWait=60000`；JDBC URL 没有 `connectTimeout` / `socketTimeout`；没开查询超时，也没开 `removeAbandoned` | 一条卡住的查询会一直占着连接。20 个连接被慢查询或等锁的语句占满以后，每个新请求都要在连接池里等 60 秒才报错 |
| Tomcat 请求线程 | Spring Boot 1.5 默认最多 200 个 | 线程在等连接、等锁、等外部调用时不会释放。用户还会反复刷新，200 个线程用完以后，所有页面（包括登录）都打不开 |
| 外部监控服务调用（`HttpUtil.get`） | 连接、读取、从连接池取连接的超时都是 `300000` 毫秒（5 分钟），失败重试 1 次；全局连接池每个目标地址最多 20 个连接 | 一个监控图页面会并行发出约 8 个请求（`monitors-chart.js`）。监控服务一慢，两三个用户就能占满 20 个连接，后面的请求在池里最长等 5 分钟。每个请求最长卡 10 分钟左右，一直占着 Tomcat 线程 |
| 异步线程池 | `sendMsgExecutor`（30–50 个线程，队列 200）、`cdrStatusExecutor`（20–50 个线程，队列 200），都是 `CallerRunsPolicy` | 队列满了以后，任务就在调用方线程（请求线程或定时任务线程）里执行，和请求争同一个只有 20 个连接的连接池 |
| 定时任务 | 没有配置 `@Scheduled` 的线程池，Spring Boot 1.5 默认只有 1 个线程 | F4 的删除一慢，其他定时任务（`SendFileMsgSchedulerTask` 每 5 分钟、`SchedulerTask` 每 8 分钟等）全部往后推迟 |

**次要问题：**
- `RecordLogAspect.execute` 上的 `@Async` 不生效：这个切面是直接 `new` 出来的，不是 Spring bean。所以 52 个带 `@Log` 的接口，每次请求都同步往 `operation_log` 写一条，多占一次连接。
- `MailServiceImpl` 的 3 个 `@Async` 没有指定执行器。工程里有两个 `ThreadPoolTaskExecutor`，Spring 无法确定用哪一个，于是退回 `SimpleAsyncTaskExecutor`，每次都新建一个线程。邮件量小，影响有限。

**整个链条**：F1–F4 的慢查询和锁等待占住连接 → 请求在连接池里各等 60 秒 → Tomcat 线程越积越多；同时监控图的外部调用一卡就是几分钟，也占着线程 → 200 个线程用完，表现为“死机”。数据越多，扫描和删除越慢，越容易触发。

## Recommendations

按“先止损、再提速、后改结构”排列，每一项都能单独上线。

### R1. 先止损：让慢请求尽快失败，不再堆积（只改配置和少量代码）

> 2026-12-09 已改（代码，尚未上线），见 `docs/Portal止损改造说明.md`。和下表的不同：语句限时 60 秒、`socketTimeout` 120 秒、`removeAbandonedTimeout` 300 秒（比建议值宽，原因见那份说明 2.2）；`HttpUtil` 只把监控图的 16 个调用改成 15 秒，报表等其他调用仍是 5 分钟，但都不再在超时后重试。

| 项 | 改为 | 说明 |
| --- | --- | --- |
| JDBC URL | 加 `connectTimeout=5000&socketTimeout=60000` | 一条语句最多卡 60 秒，连接会被释放 |
| Druid | `maxWait` 从 60000 改为 5000–10000；`setQueryTimeout(30)`；开启 `removeAbandoned=true`、`removeAbandonedTimeout=180`、`logAbandoned=true` | 拿不到连接时尽快报错，被占住不还的连接会被回收，并记录在日志里 |
| `HttpUtil.get`（监控图调外部服务） | 超时从 300000 改为 10000–15000，不再重试 | 外部服务慢的时候，页面最多等十几秒就报错，不再占着线程 |
| 定时任务 | 配 `ThreadPoolTaskScheduler`，例如 5 个线程 | 一个任务慢，不再拖住其他任务 |
| 异步线程池 | 拒绝策略按任务性质改：CDR 状态类任务改为丢弃并记日志，或者调大队列 | 避免请求线程自己去执行后台任务 |
| `MailServiceImpl` 的 `@Async` | 改为 `@Async("sendMsgExecutor")`，或者新增一个邮件专用的线程池 | 不再每次新建线程 |

### R2. 提速：表结构和 SQL

> 2026-12-09 已改（代码和 SQL 脚本，尚未上线），见 `docs/Portal表结构与SQL改造说明.md`。和下文的不同：`cdr` 另加了 `(OSsID, TimeMark)`、`(StatusCode)`、`(RecipientAddresses)` 三个索引；`sms_cdr_info` 原本就有按 `timemark` 等的索引（F2 表里“只有主键”不准确），这次补的是主键、`msg_id`、`filename`；分批删除的方法名为 `purgeCdrBefore`，不开事务。

1. **`cdr` 改为 InnoDB，并加上覆盖索引**（低峰期执行，由 DBA 评估方式）：
   ```sql
   ALTER TABLE cdr ENGINE=InnoDB,
     ADD INDEX idx_cdr_tm_type_o (TimeMark, CDRType, OSsID, StatusCode),
     ADD INDEX idx_cdr_ct_type_r (CDRTime, CDRType, RSsID, StatusCode);
   ```
   - InnoDB 是行锁，读用多版本快照，查询和写入、删除不再互相挡住。
   - 两个索引分别覆盖 F1 的两条统计 SQL。第二个索引也能让 F4 的删除走索引。
   - 如果下拉框 `selectCodes` 要保留，再加 `INDEX (StatusCode)`；或者干脆改成读状态码配置表。
2. **建表语句同步改**：`CdrMapper.xml` 的 `createNewTable` 改为 InnoDB 并带上上面的索引；`SmsCdrInfoMapper.xml`、`SmsFileInfoMapper.xml` 的建表语句补上按 `timemark` 的索引。否则以后新建的表又会回到没有索引的状态。
3. **SQL 改写，把函数从列上挪到常量上**：
   - `UNIX_TIMESTAMP(c.TimeMark)*1000 between #{a} and #{b}` 改为 `c.TimeMark between FROM_UNIXTIME(#{a}/1000) and FROM_UNIXTIME(#{b}/1000)`；
   - `from_unixtime(cdr.CDRTime/1000) between date_sub(now(), INTERVAL 60 MINUTE) AND now()` 改为 `cdr.CDRTime >= (UNIX_TIMESTAMP() - 3600) * 1000`。
   - 涉及 F1、F2 表里的全部语句，以及 `BackupCdrTask` 里注释掉的那段。
4. **每小时的删除改为分批**：`DELETE FROM cdr WHERE CDRTime < ? LIMIT 10000`，循环执行到影响行数为 0，每批之间停 100 毫秒。配合第 1 条的 `CDRTime` 索引，每批只锁一小段。

### R3. 改结构：统计页不再扫原始 CDR

- **最简单**：`groupByOSSIDAndStatus()` 的结果在 Redis 里缓存 30–60 秒。Portal 已经有 `@EnableCaching` 和 `RedisCacheManager`，加 `@Cacheable` 即可。同时打开页面的人再多，每分钟也只扫一次。
- **更好**：新增汇总表，比如 `cdr_status_minute(minute, direction, ssid, status_code, cnt)`。定时任务每分钟把上一分钟的增量汇总进去，页面只查汇总表，时间窗口也可以放宽到 9 小时甚至一天，不再受 `cdr` 只保留 1–2 小时的限制。
- 要先和业务确认这个页面的统计窗口：现在入方向是 540 分钟，出方向是 60 分钟，而原始数据只保留约 1–2 小时。

### 预期效果
- 有了 R1：数据库慢的时候，页面会报错或者变慢，但不会整个“死机”，恢复后自动正常，不用重启。
- 有了 R2：统计 SQL 从全表扫描变成索引范围扫描，耗时从与表大小成正比，变成与时间窗口内的行数成正比；删除不再长时间锁表。
- 有了 R3：统计页的耗时与 `cdr` 的大小无关。

## Risks & Open Questions

- 写入 `cdr` 的程序不在 Portal 里。需要确认是谁、以什么速率写入，以及改为 InnoDB 后它的批量写入性能（必要时让它批量提交）。
- 大表 `ALTER` 的耗时和锁：数据只保留 1–2 小时，可以先让 `backupCDR()` 的“改名、新建”流程在低峰期切一张新的 InnoDB 空表，旧表改名保留，不用在原表上 `ALTER`。
- `sms_cdr_info`、`sms_file_info` 是按月分表的历史表，报表查询的范围和数据量还没有看到，按 Druid 监控页的结果再定要加哪些索引。
- MySQL 服务器本身的配置（缓冲池大小、慢查询阈值）没有看到。改成 InnoDB 后要确认 `innodb_buffer_pool_size` 足够。
