# Portal 表结构与 SQL 改造说明

> 日期：2026-12-09。对应《Portal 访问 MySQL 慢与卡死分析》（`docs/designs/2026-11-25-mysql-slow-query-hang-analysis.md`）的 R2“提速”，即优化清单的第 8～13 项。第 1～7 项见《Portal 止损改造说明》。
> 新的完整建表语句：`db/2026-12-09-cdr-tables-schema.sql`；已有数据库的改造语句：`db/2026-12-09-cdr-tables-migrate.sql`。

## 1. 改了什么

| # | 内容 | 改之前 | 改之后 |
| --- | --- | --- | --- |
| 8 | `cdr` 的存储引擎 | MyISAM：表级锁，查询、写入、删除互相等 | InnoDB：行锁，读走快照，互不挡 |
| 9 | `cdr` 的索引 | 只有主键，统计和列表都扫全表 | 5 个索引，见 2.1 |
| 10 | 建表语句（`createNewTable`） | `cdr` 是 MyISAM、只有主键；`sms_cdr_info`、`sms_file_info` 没有主键 | 和 9 一样；两张 sms 表加主键和缺的索引，见 2.2、2.3 |
| 11 | SQL 里把函数套在列上 | `CdrMapper.xml` 4 处、`SmsCdrInfoMapper.xml` 2 处、`BackupCdrTask` 1 处，都用不上索引 | 函数挪到常量一侧，见第 3 节 |
| 12 | 状态码下拉框 `selectCodes` | `GROUP BY StatusCode` 扫全表 | 走 `idx_cdr_status`，只读索引 |
| 13 | 每小时的删除 | `DELETE FROM cdr WHERE CDRTime < ?` 一条语句，扫全表、整表加锁 | 按 `CDRTime` 索引每次删 1 万条，批间停 100 毫秒，见第 4 节 |

### 1.1 和分析结论的出入

分析里说 `sms_cdr_info` 的建表语句“只有主键”，实际上它已经有按 `timemark`、`ssid`、`status` 等的 6 个索引，而且是 InnoDB。这次对照它的查询，发现缺的是另外两样：

- 收到 DR 时更新状态的 `updateDRStatus`（`WHERE msg_id = ? AND msisdn = ?`）：`msg_id` 上没有索引，只能先按 `msisdn` 的前缀找。
- 按文件查的 `queryMaxLine`、`groupByCdrStatus`（`WHERE filename = ?`）：`filename` 不是任何索引的第一列。

另外，这两张 sms 表都没有主键，只有一个 `INDEX (id)`。InnoDB 会给它们生成一个隐藏的主键。

## 2. 新的表结构

### 2.1 `cdr`

| 索引 | 列 | 给谁用 |
| --- | --- | --- |
| `PRIMARY` | `ID` | |
| `idx_cdr_tm_type_o` | `TimeMark, CDRType, OSsID, StatusCode` | 入方向成功率 `groupByOSSIDAndStatus`、按状态码 / CDR 类型的统计、CDR 列表（按 `TimeMark` 范围、排序） |
| `idx_cdr_ct_type_r` | `CDRTime, CDRType, RSsID, StatusCode` | 出方向成功率 `groupByRSSIDAndStatus`、每小时的分批删除 |
| `idx_cdr_ossid_tm` | `OSsID, TimeMark` | 一个客户一个批次的状态 `groupByCodesBetweenTimeStamp` |
| `idx_cdr_status` | `StatusCode` | 状态码下拉框 `selectCodes` |
| `idx_cdr_recipient` | `RecipientAddresses` | 按号码查 CDR `selectCdrByReciptAddr` |

两个成功率统计的索引是覆盖索引：要用的列都在索引里，不用回表。代价是每写一条 CDR 多维护 5 个索引。`cdr` 只保留 1～2 小时的数据，索引不大。

### 2.2 `sms_cdr_info`（以及每月的 `sms_cdr_info_{yyyyMM}`）

- `INDEX (id)` 改为 `PRIMARY KEY (id)`。
- 新增 `msg_id_index (msg_id)`、`filename_status_index (filename, status)`。
- 原有的 6 个索引不变。

### 2.3 `sms_file_info`（以及每月的 `sms_file_info_{yyyyMM}`）

- `INDEX (id)` 改为 `PRIMARY KEY (id)`。
- 新增 `start_time_index (start_time)`：按时间段查文件、按 `start_time` 排序。
- 新增 `ssid_start_time (ssid, start_time)`：一个客户一个时间段的文件，`queryDaySubmitCounts`。

## 3. SQL 改写（第 11 项）

| 位置 | 原来 | 现在 |
| --- | --- | --- |
| `CdrMapper.xml` `selectPageByConditionCdr`、`groupByCodesBetweenTimeStamp` | `UNIX_TIMESTAMP(c.TimeMark)*1000 between #{a} and #{b}` | `c.TimeMark between FROM_UNIXTIME(#{a}/1000) and FROM_UNIXTIME(#{b}/1000)` |
| `CdrMapper.xml` `groupByRSSIDAndStatus` | `from_unixtime(cdr.CDRTime/1000) between date_sub(now(), INTERVAL 60 MINUTE) AND now()` | `cdr.CDRTime between (UNIX_TIMESTAMP() - 3600) * 1000 AND UNIX_TIMESTAMP() * 1000` |
| `CdrMapper.xml` `groupByRSSIDAndStatusPreHour` | 同上，540 分钟 | 同上，`32400` 秒 |
| `SmsCdrInfoMapper.xml` `selectPageByConditionCdr`、`selectAllByConditionCdr` | `UNIX_TIMESTAMP(c.timemark)*1000 between ...` | `c.timemark between FROM_UNIXTIME(.../1000) and FROM_UNIXTIME(.../1000)` |
| `BackupCdrTask.backupSMSCDRInfo`（月备份，调用它的定时任务现在注释掉了） | `UNIX_TIMESTAMP(timemark)*1000 between 1 and X` | `timemark <= FROM_UNIXTIME(X/1000)` |

结果和原来相同：`FROM_UNIXTIME` 和 `UNIX_TIMESTAMP` 都按 MySQL 会话的时区换算，换的方向相反；毫秒除以 1000 得到带小数的秒，比较时和原来一样精确到秒。

## 4. 每小时的删除（第 13 项）

- `CdrMapper.xml` 新增 `deleteBefore`：`DELETE FROM cdr WHERE CDRTime < #{before} LIMIT #{limit}`，走 `idx_cdr_ct_type_r`。
- `ICdrService.purgeCdrBefore(before, batch, pauseMs, maxBatches)`：循环删除，删到不满一批为止。批与批之间停 `pauseMs`；最多删 `maxBatches` 批，没删完的下个小时接着删。
- `BackupCdrTask.deleteSMSCDRInfo` 改为 `purgeCdrBefore(一小时前, 10000, 100, 500)`，即每批 1 万条、一次最多 500 万条，并记一条 INFO：删了多少、用了多久。
- **事务**：Portal 的事务是按方法名配置的（`TransactionalConfig`），`delete*` 会开一个事务。要是叫 `deleteBeforeInBatches`，所有批次会在同一个事务里，锁一直持有到最后，分批就没有意义了。所以方法名叫 `purgeCdrBefore`，并把它加进 `TransactionalConfig` 的 NOT_SUPPORTED 列表，每批单独提交。

## 5. 上线步骤

1. **先看现在的表**：执行 `2026-12-09-cdr-tables-migrate.sql` 开头注释里的 `SHOW CREATE TABLE` 和表大小查询。
   - 改造语句是按旧建表语句的样子写的。线上的表如果被手工改过（比如已经有某个索引），去掉对应的那一项。
2. **低峰期改表**：`cdr` 二选一。
   - **1A 原地改**：一条 `ALTER`。MyISAM 不支持在线改表，改的这段时间写入要等，时间大约是复制一遍表的时间。`cdr` 只有 1～2 小时的数据，通常不长。
   - **1B 换表**：新建一张空的 InnoDB 表，`RENAME` 一瞬间换过去，再把最近 2 小时的数据拷回来。旧表留着，确认没问题再删。适合 `cdr` 很大、不能停写的时候。
   - `sms_cdr_info`、`sms_file_info` 已经是 InnoDB，用 `ALGORITHM=INPLACE, LOCK=NONE` 在线改，改的时候照常读写。
   - 每月的 `_yyyyMM` 表，用脚本第 4 步的查询生成同样的 `ALTER`。
3. **再上新的 Portal**：带第 3、4 节的 SQL 和删除改动。
   - 先改表后上代码：旧代码在新表上也能跑，只是还用不上索引。
   - 反过来也可以：新代码在旧表上照样能跑，只是在 MyISAM 上分批删除的效果差一些。
4. **检查**：执行脚本最后的 `EXPLAIN`，`key` 一列应是新索引的名字，`type` 不是 `ALL`。看 Portal 日志里每小时一条的 `cdr: N rows before ... deleted in ... ms`。
5. **写 `cdr` 的程序不在 Portal 里**：改成 InnoDB 后它逐条自动提交的写入会比 MyISAM 慢一些。量大时请它改成批量提交，并确认它没有依赖 MyISAM 的特性（例如 `INSERT DELAYED`）。

## 6. 验证

在测试机 A 的 MySQL 8.0.40 上建了一个临时库，跑完后已删掉：

| 测试 | 做法 | 结果 |
| --- | --- | --- |
| 改造（1A、2、3） | 按旧建表语句建 MyISAM 的 `cdr` 和旧的两张 sms 表，插样本数据，执行改造脚本 | 3 条 `ALTER` 都成功；`cdr` 变成 InnoDB；三张表的索引和 `schema.sql` 一致 |
| 改写后的 SQL | 用样本数据执行第 3 节的每条 SQL | 结果正确：最近 1 小时出方向 1 条，最近 9 小时 3 条；按批次统计、按时间查文件行都对 |
| 索引是否用上 | 对 8 条查询、删除、更新做 `EXPLAIN` | 都用了新索引，没有 `ALL`。只有 9 小时的入方向统计在 5 行的小表上选了扫整个索引（`type=index`），数据多时是范围扫描 |
| 分批删除 | 反复执行 `deleteBefore`（`LIMIT 1`） | 删掉 2 条一小时前的数据，第 3 次删 0 条结束，剩 3 条 |
| 换表（1B） | 执行 1B 的 5 步 | 换表后新写的一条 ID 是 1000005，拷回的 3 条保留原 ID，没有冲突；旧表仍是 MyISAM，保留着 |
| 新库建表 | `schema.sql` 连续执行两遍 | 三张 InnoDB 表建好；第二遍不报错、不改变 |
| Java | 用 JDK 17、`--release 8` 编译改动的 5 个文件 | 报错的都是 Lombok 生成的 getter、setter 和 `log`（项目的 Lombok 1.16.12 在 JDK 17 上不能运行，和这次改动无关），新加的代码没有错误 |

**没有做的**：

- 没有在线上的表结构和数据量上试，线上 MySQL 的版本也不知道。脚本用的语法 5.6 以上都支持；索引的列长度都在 767 字节以内，5.6 也没问题。
- 没有完整构建、启动 Portal，要在 JDK 8 环境做。

## 7. 改动的文件

| 文件 | 改动 |
| --- | --- |
| `db/2026-12-09-cdr-tables-schema.sql`（新） | 三张表的完整建表语句 |
| `db/2026-12-09-cdr-tables-migrate.sql`（新） | 已有库的改造、检查、回退 |
| `quicklaunch-persistence/.../mapper/xml/CdrMapper.xml` | 4 处 SQL；建表 InnoDB 和 5 个索引；`deleteBefore` |
| `quicklaunch-persistence/.../mapper/CdrMapper.java` | `deleteBefore` |
| `quicklaunch-persistence/.../mapper/xml/SmsCdrInfoMapper.xml` | 2 处 SQL；建表加主键和 2 个索引 |
| `quicklaunch-persistence/.../mapper/xml/SmsFileInfoMapper.xml` | 建表加主键和 2 个索引 |
| `quicklaunch-service/.../ICdrService.java`、`impl/CdrServiceImpl.java` | `purgeCdrBefore` |
| `quicklaunch-web/.../job/BackupCdrTask.java` | 每小时分批删除；月备份里的 1 处 SQL |
| `quicklaunch-web/.../config/TransactionalConfig.java` | `purgeCdrBefore` 不开事务 |

## 8. 回退

- 表：见改造脚本最后的“Back”。InnoDB 和索引对旧代码没有坏处，一般不需要退。
- 代码：用部署前的 Portal jar。`portal` 目录不在 git 里，改之前的文件没有版本记录。
