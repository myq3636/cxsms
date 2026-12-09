# Portal 止损改造说明

> 日期：2026-12-09。对应《Portal 访问 MySQL 慢与卡死分析》（`docs/designs/2026-11-25-mysql-slow-query-hang-analysis.md`）的 R1“先止损”，即优化清单的第 1～7 项。
> 目标：数据库或外部服务变慢时，Portal 报错或变慢，但不再整个“死机”；恢复后自动正常，不用重启。

## 1. 背景

分析里的链条：

1. 慢查询和锁等待占住数据库连接。
2. 请求在连接池里各等 60 秒。
3. 监控图调外部服务一卡就是几分钟。
4. 定时任务只有一个线程，异步线程池满了又回到请求线程里执行。
5. 最后 Tomcat 的 200 个请求线程用完，所有页面（包括登录）都打不开。

这次的改动都是给每一层加上限：到时间就报错、放手，不再无限地等。

## 2. 改了什么

| # | 位置 | 改之前 | 改之后 |
| --- | --- | --- | --- |
| 1 | JDBC URL（`application-*.properties`） | 没有连接、读取超时 | 加 `connectTimeout=5000&socketTimeout=120000` |
| 2 | 连接池 Druid（`DruidConfig`、`application-*.properties`） | 拿不到连接时等 60 秒；语句不限时；借走不还的连接不回收 | 等连接 `maxWait` 10 秒；语句 60 秒后在 MySQL 上停止（`queryTimeout`）；借出超过 300 秒不还的连接收回，并在日志里记下是哪段代码借的（`removeAbandoned`、`logAbandoned`） |
| 3 | 调外部服务 `HttpUtil` | 所有调用超时 5 分钟，超时后再重试一次（最长约 10 分钟）；从连接池取连接也等 5 分钟 | 监控图的调用超时 15 秒（`http.monitor.timeout-ms`）；所有调用超时后都不再重试；从连接池取连接最多等 10 秒；其他调用（报表、账单、各种列表）仍是 5 分钟 |
| 4 | 定时任务（新 `SchedulerConfig`） | 只有 1 个线程，一个任务慢，其他全部往后推 | 5 个线程（`scheduler.pool-size`） |
| 5 | 异步线程池（`AsycTaskExecutorConfig`） | 两个池的队列都是 200，满了由调用方线程（请求线程、定时任务线程）执行 | 发消息 `sendMsgExecutor`：队列加到 2000，满了仍由调用方执行（消息不能丢），记 WARN；CDR 状态刷新 `cdrStatusExecutor`：满了丢弃这一次，记 WARN（下一轮定时任务会再刷新） |
| 6 | 发邮件 `MailServiceImpl` | 3 个 `@Async` 没指定线程池，每封邮件新建一个线程 | `@Async("mailExecutor")`，新的邮件线程池：2～4 个线程，队列 200，满了由调用方执行 |
| 7 | 操作日志 `RecordLogAspect` | `execute` 上的 `@Async` 不生效（切面是 `new` 出来的，不归 Spring 管），每个带 `@Log` 的请求在请求线程里同步写一条 `operation_log`；写日志出错时，异常会替换掉接口本来的返回 | 去掉这个 `@Async`。它包着控制器调用、要返回结果，真生效了反而会让接口返回空。日志记录仍在请求线程里生成（要读请求头），只有插入交给新的 `opLogExecutor`（2～4 个线程，队列 2000，满了由调用方执行）；插入失败只记 WARN，不影响接口 |

### 2.1 第 3 项为什么不是所有调用都改成 15 秒

`HttpUtil.get` 被 `ThirdPartyLoginHelper` 的 32 个方法使用，分两类：

- **监控图**的查询：方法名带 `ForMonitor` 的 14 个，加上 `queryGap`、`queryTopSenderDetail`，共 16 个。一个监控图页面会同时发出约 8 个，监控服务一慢就会占满。这些改用 `HttpUtil.getForMonitor(url)`，超时 15 秒。
- **其他** 16 个：报表（`queryCdrSummary`、`queryProvinceReport` 等）、账单、客户和国家列表。按长时间段查的报表本来就可能超过 15 秒，统一改短会让它们失败，所以仍是 5 分钟。

重试原来对超时也会重试一次，一次请求最长要等两倍的超时，现在超时不再重试。服务端断开空闲连接（`NoHttpResponseException`）仍然重试一次，那种情况重试是有用的。

### 2.2 第 1、2 项为什么取 60 秒、120 秒

分析里建议语句限 30 秒、读取超时 60 秒。这里放宽到 60 秒、120 秒，原因：

- **每小时一次的 CDR 删除**（`BackupCdrTask`，`DELETE FROM cdr WHERE CDRTime < ?`）在没有索引的大表上可能超过 30 秒。
  - 超过 `queryTimeout` 时，MySQL 停止这条语句。`cdr` 是 MyISAM，已经删掉的行不会恢复，所以下一个小时会接着删，不会越积越多。
  - 等优化清单第 13 项（按索引分批删）做了以后，可以再收紧。
- **按长时间段查的报表 SQL** 也可能超过 30 秒。
- `socketTimeout` 比 `queryTimeout` 长：正常情况由 MySQL 先停止语句，连接还能继续用；只有 MySQL 本身没有响应时，才由 `socketTimeout` 断开连接。
- `removeAbandonedTimeout`（300 秒）比这两个都长：只收回真正被借走不还的连接，不会误收正在执行的语句。

这几个值都写在配置文件里，按实际情况调整后重启生效。

## 3. 新增和修改的配置项（`application-prod.properties`、`application-dev.properties`）

| 配置 | 值（代码里的默认值） | 作用 | 生效方式 |
| --- | --- | --- | --- |
| `spring.datasource.url` 的 `connectTimeout` | `5000` | 连 MySQL 的超时（毫秒） | 重启 |
| `spring.datasource.url` 的 `socketTimeout` | `120000` | 等 MySQL 返回数据的超时（毫秒），MySQL 没有响应时断开 | 重启 |
| `spring.datasource.maxWait` | `10000`（原 `60000`） | 从连接池拿连接最多等多久（毫秒），20 个连接都被占用时尽快报错 | 重启 |
| `spring.datasource.queryTimeout` | `60` | 一条 SQL 最多执行多少秒，超过由 MySQL 停止 | 重启 |
| `spring.datasource.removeAbandoned` | `true` | 是否收回借出太久不还的连接 | 重启 |
| `spring.datasource.removeAbandonedTimeout` | `300` | 借出多少秒算“不还” | 重启 |
| `spring.datasource.logAbandoned` | `true` | 收回时在日志里记下借连接的代码位置 | 重启 |
| `scheduler.pool-size` | `5` | `@Scheduled` 定时任务的线程数 | 重启 |
| `http.monitor.timeout-ms` | `15000` | 监控图调后台监控服务的超时（毫秒），不重试 | 重启 |

新增的 6 项在代码里都有默认值，配置文件里不写也按上表执行。但 `spring.datasource.url` 的两个超时和 `maxWait` 是改已有的配置，**服务器上如果用的是自己的一份配置文件（不是 jar 里的），要在那份文件里同样修改**。

## 4. 改动的文件

| 文件 | 改动 |
| --- | --- |
| `quicklaunch-web/src/main/resources/config/application-prod.properties`、`application-dev.properties` | 第 3 节的配置 |
| `quicklaunch-web/.../config/DruidConfig.java` | 读 `queryTimeout`、`removeAbandoned`、`removeAbandonedTimeout`、`logAbandoned` 并设到连接池 |
| `quicklaunch-common/.../util/HttpUtil.java` | 取连接最多等 10 秒；超时不重试；新增 `get(url, timeoutMs)`、`getForMonitor(url)`、`setMonitorTimeoutMs` |
| `quicklaunch-web/.../config/HttpTimeoutConfig.java`（新） | 启动时把 `http.monitor.timeout-ms` 设给 `HttpUtil` |
| `quicklaunch-service/.../util/ThirdPartyLoginHelper.java` | 16 个监控图查询改用 `getForMonitor` |
| `quicklaunch-web/.../config/SchedulerConfig.java`（新） | 定时任务线程池 |
| `quicklaunch-web/.../config/AsycTaskExecutorConfig.java` | 两个池的拒绝策略，新增 `mailExecutor`、`opLogExecutor`，满了时记 WARN（同一个池每分钟最多一条） |
| `quicklaunch-service/.../impl/MailServiceImpl.java` | 3 个 `@Async` 指定 `mailExecutor` |
| `quicklaunch-web/.../aspect/RecordLogAspect.java` | 去掉 `@Async`，插入交给 `opLogExecutor` |

## 5. 验证

- **编译**：在测试机 A 上用 JDK 17、`--release 8` 和 Portal 的依赖，编译了改动的 8 个 Java 文件，没有错误。
- **行为**：在测试机 A 上用一个小程序直接调用改过的类：

  | 检查 | 结果 |
  | --- | --- |
  | 对一个接受连接、从不应答的地址调 `getForMonitor`（超时设 1.5 秒） | 1.6 秒失败，只连了 1 次（没有重试） |
  | 同样调 `get(url, 2000)` | 2.0 秒失败，只连了 1 次 |
  | `cdrStatusExecutor` 塞 260 个任务（50 个线程 + 队列 200） | 多出的 10 个被丢弃，记了一条 WARN，没有异常，也没有在调用方线程里执行 |
  | `sendMsgExecutor` 塞满后再交一个任务 | 在调用方线程里执行（没有丢），记了一条 WARN |

- **没有做的**：
  - 没有完整编译、启动 Portal。正式的构建要 JDK 8，测试机上没有；之前下载 JDK 8 被拒绝了。
  - 没有在真实流量下验证。
  - 建议上线前在 JDK 8 环境完整构建一次，启动后看日志：没有 Bean 创建错误，`portal-scheduler-` 线程在跑定时任务。Druid 监控页（`/druid`）里的连接池配置应显示 `maxWait=10000`、`removeAbandoned=true`。

### 5.1 编译时发现的另一个问题（没有改）

`quicklaunch-common` 里的 `base/MonitorReport.java`、`util/QuotaManagerUtil.java` 各有一行没有用到的 import：`com.sun.org.apache.bcel.internal.generic.RETURN` / `NEW`。这是 JDK 内部的类，JDK 8 能编译，JDK 9 及以上编译不过。这次只在 A 的编译副本里删掉了这两行，仓库里没有改。以后升级 JDK 前要删掉。

## 6. 上线后要注意

- **日志里的新 WARN**：
  - `thread pool … full`：线程池满了，同一个池每分钟最多记一条，带这段时间的次数。`cdrStatusExecutor` 满了丢的是 CDR 状态刷新，下一轮会补上；其他池满了说明发消息或写日志跟不上。
  - Druid 的 `abandon connection`：有连接借出超过 300 秒没还，日志里有借连接时的调用栈，按它找到没关连接的代码。
  - `operation log not written`：写 `operation_log` 失败。
- **原来会卡几分钟的地方，现在会直接报错**：
  - 监控图：后台监控服务 15 秒没有响应时，这张图显示查询失败。
  - SQL 超过 60 秒：报表页报错，缩短时间范围后再查。
  - 连接池等 10 秒拿不到连接：这个请求报错。
- **定时任务可以同时跑了**：原来所有定时任务排队执行，现在最多 5 个同时跑。同一个任务仍不会和自己重叠。几个任务之间如果有隐含的先后依赖（原来靠排队保证），要留意。
- **`removeAbandoned` 的开销**：打开后，Druid 每次借连接都会记下调用栈，有少量开销。确认没有连接泄漏后，可以把 `spring.datasource.removeAbandoned` 改为 `false`。

## 7. 回退

- 配置：`maxWait` 改回 `60000`，`spring.datasource.url` 去掉两个超时；其余新增项删掉或改回（`queryTimeout=0` 表示不限时，`removeAbandoned=false`）。重启。
- 代码：`portal` 目录不在 git 里，改之前的文件没有版本记录。需要整体回退时，用部署前的 Portal jar。
