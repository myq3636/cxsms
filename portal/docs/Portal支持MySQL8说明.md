# Portal 支持 MySQL 8 与整体构建测试

> 日期：2026-12-10。两件事：① Portal 改为支持 MySQL 8.0（仍支持 5.7）；② 第一次把整个 Portal 用 JDK 8 构建、在测试机 A 上启动，用真实的登录流程测试前几轮的改动。
> 代码里的注释引用本文，例如 `docs/Portal支持MySQL8说明.md`。

## 1. MySQL 8

### 1.1 问题

在 A 上（MySQL 8.0.40）启动 Portal，连不上数据库：

```
java.sql.SQLException: Unknown system variable 'query_cache_size'
```

项目用的驱动是 MySQL Connector/J 5.1.38（2016 年），连接时会读 `query_cache_size`，MySQL 8 已经去掉了这个变量。也就是说，**原来的 Portal 不能连 MySQL 8**，正式环境现在能用，说明用的是 MySQL 5.x。

### 1.2 改动

| 内容 | 改动 |
| --- | --- |
| 驱动 | `pom.xml`：`mysql:mysql-connector-java:5.1.38` 换成 `com.mysql:mysql-connector-j:8.0.33`。官方支持 MySQL 5.7 和 8.0，也支持 MySQL 8 默认的认证方式 `caching_sha2_password`；Java 8 可用 |
| 驱动类名 | 两个 `.example` 改为 `com.mysql.cj.jdbc.Driver`。**原来的 `com.mysql.jdbc.Driver` 仍然能用**（新驱动保留了它，启动时打一行 deprecated 的提示），正式环境的配置可以不改 |
| `MpGenerator`（开发时手工运行的代码生成器） | 驱动类名同上 |
| GROUP BY 的顺序 | MySQL 8 的 GROUP BY 不再隐含排序。下面 4 个查询的结果直接给页面下拉框或列表，加了 `ORDER BY`，顺序和原来一样：状态码下拉框（`CdrMapper.selectCodes`）、路由的国家列表（`RoutingInfoMapper`、`OPRoutingInfoMapper`）、APP 点击统计（`AppInfoMapper`）。其他 GROUP BY 的结果都放进 Map 或只取计数，顺序无关 |
| `sms_file_info.rssid` | 实体 `SmsFileInfo` 有这一列（发文件短信时指定的通道），但月备份表的建表语句（`SmsFileInfoMapper.createNewTable`）和《Portal表结构与SQL改造说明》的全量建表语句（`db/2026-12-09-cdr-tables-schema.sql`）都漏了。按那份建表语句新建的库，发文件短信会出错。两处都补上了，月备份也会带上这一列；`-migrate.sql` 加了一条“没有这一列时”执行的 ALTER |

### 1.3 检查过、不用改的

| 检查 | 结果 |
| --- | --- |
| MySQL 8 新增的保留字（`groups`、`rank`、`row`、`rows`、`system`、`window`、`function`、`of` 等）作表名、列名 | 没有（路由表的 `groups` 原来就改成了 `group_keys`） |
| `GROUP BY … ASC/DESC`（8.0 里是语法错误） | 没有 |
| 8.0 删掉的函数（`PASSWORD()`、`ENCODE()`、`ENCRYPT()` 等） | 没有 |
| 时间：DATETIME 经新驱动写入、读出 | 不偏移（见 2.4）。新驱动 8.0.23 以后默认按 JVM 的时区处理，和 5.1 的行为一样，连接串不用加 `serverTimezone` |
| 连接池 Druid 1.1.5 | 和新驱动一起正常工作（启动、查询、连接检查） |

### 1.4 部署注意

- 正式环境还是 MySQL 5.7：换驱动后照常可用，配置可以不改。
- 换成 MySQL 8 时：
  - 数据库用户如果是 MySQL 8 默认的 `caching_sha2_password`，并且连接串里是 `useSSL=false`，要在连接串加 `allowPublicKeyRetrieval=true`；或者把这个用户改为 `mysql_native_password`。
  - MySQL 8 默认的 `sql_mode` 含 `ONLY_FULL_GROUP_BY`、`STRICT_TRANS_TABLES`。A 上的测试库是 `STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION`，测试中没有出错；正式库换版本时建议沿用原来 5.7 的 `sql_mode`，再逐步收紧。
- `sms_file_info` 如果没有 `rssid` 列（`SHOW COLUMNS FROM sms_file_info LIKE 'rssid'`），执行 `-migrate.sql` 里的 3B。

## 2. 整体构建和启动测试（测试机 A）

### 2.1 构建

A 上原来就有 JDK 8（`/usr/local/java/jdk1.8.0_481`）和 Maven 3.9.16（网关指标采集工具的 Maven Wrapper 下载的）。用仓库里的代码（只取 git 管理的文件，不含真实配置）构建：

- `mvn package`：4 个模块全部成功，**原来的 Lombok 1.16.12 不用改**。
- 项目的 36 个单元测试全部通过。
- 打出的 jar 里是 fastjson 1.2.83、Shiro 1.13.0、Connector/J 8.0.33。

### 2.2 测试环境

| 项目 | 做法 |
| --- | --- |
| 启动 | JDK 8，`java -cp 解开的jar org.springframework.boot.loader.JarLauncher --spring.profiles.active=fulltest`；只监听 `127.0.0.1:19530` |
| 数据库 | A 上 MySQL 8.0.40 的临时库 `portal_fulltest`：仓库里的 3 个建表脚本，加上按实体类生成的其余 30 张表，加上代码里直接用的 3 张表（见 2.5）；测试账号：超级管理员、普通管理员、待审批的管理员、客户端用户（密码都是明文，测试登录后自动转成哈希）；客户按 `site` 分在 POP1、POP2 和不在任何网关 |
| Redis | 测试网关 Redis 的第 9 个库（网关用第 0 个） |
| 对外地址 | 计费、短信网关、钉钉、CM 等都指向 `127.0.0.1:9`（连不上，什么也发不出去） |
| 邮件 | A 上起一个只收不发的本地邮件服务（`127.0.0.1:2525`），管理员登录的验证码、找回密码的短码从它收到的邮件里取 |
| 路由 | 配两套网关：POP1 读测试网关真实的状态（第 0 个库，只读），POP2 用第 9 个库。这次不发布路由（同一个 Redis 的发布订阅不分库，发布会让真实网关 reload；发布已在路由预览上测过） |
| 密钥 | 数据库、Redis 的密码从环境变量读；JWT、MFA pepper 等测试时随机生成 |

`thirdParty.properties`：`ResourcesConfig` 在类加载时读它，jar 里没有（真实文件不进 git）就启动失败。测试时用 `.example` 复制了一份；部署时按《Portal纳入git说明》复制三个 `.example` 即可。

### 2.3 启动

旧驱动 5.1.38 连 MySQL 8 失败（1.1）。换成 8.0.33 后启动成功（约 14 秒），启动日志里新加的检查都生效了：

- `password hashing on (password columns: admin_info 128, user_info 128)`
- `callbacks taken from 10.255.255.1`、`cors.allowed-origins empty: no cross-site calls`
- `routing v2: gateways [POP1, POP2]`（两套网关都连上了 Redis）
- 测试配置里有意保留了旧的驱动类名，日志里只有一行 deprecated 提示，连接正常。

### 2.4 接口测试结果

| 检查 | 结果 |
| --- | --- |
| 错误的密码 | 拒绝：“用户名或密码错误” |
| 待审批的管理员登录 | “please wait for approval” |
| 超级管理员登录：密码 → 邮件收到 8 位验证码 → 校验 → token | 通过 |
| 普通管理员登录 | 通过 |
| 登录后再次登录（密码已经是哈希） | 通过 |
| 数据库里的密码 | 4 个账号都变成 `pbkdf2$120000$…`（明文的在登录成功时转换，重置的直接存哈希） |
| 管理员列表、个人信息的返回 | 没有密码的值 |
| 不带 token 访问要登录的接口 | 拒绝 |
| 随便写的 token 访问要登录的接口（`/admin/user/updatePwd`） | 拒绝，没有执行（S11） |
| 按旧方式（用户名作密钥）伪造的 token | 拒绝（S1） |
| 伪造的 token 访问免登录接口 | 当作没登录 |
| 客户端用户登录 | 通过 |
| 忘记密码 → 邮件里的短码 → 重置 → 用新密码登录 | 通过 |
| 给已注册的账号申请注册验证码 | 拒绝：“用户名已存在”（S10） |
| 从不允许的地址调 DR 回调 | 403（S11 来源限制） |
| 别的网站的跨域预检 | 没有 `Access-Control-Allow-Origin`（S8） |
| `;/../` 的路径 | 400（Shiro 1.13 的 `InvalidRequestFilter`） |
| 带 `@type` 的请求体 | 拒绝：`safeMode not support autoType`（fastjson 1.2.83） |
| 路由文件列表 POP1 / POP2 | POP1：RTCUST，2 个默认文件来自真实网关的 Redis；POP2：FTB，没有默认文件；FTC 列在“没有分到网关” |
| 没配的网关 | “没有这个网关：POP7” |
| POP1 的规则 | 显示真实网关的 Core（CoreEngine1、CoreEngine4） |
| `showRoutingCompare`（不带网关） | 按客户找到 POP1 |
| 在 POP2 保存规则 | 成功；`updated_at` 和数据库当前时间相差的秒数等于测试到查询的间隔，**时间没有偏移** |
| 普通管理员改路由 | 拒绝 |
| 38 个不带参数的 GET 页面接口 | 返回里都没有 SQL 错误；启动以来日志里 0 个 SQL 异常 |

日志里另有几条接口异常：`For input string: ""`、`String index out of range: 4`，是部分报表接口不带参数调用时解析参数出错，原来就有，和这次的改动无关。

测试后：测试实例和本地邮件服务停掉，`portal_fulltest` 删除，Redis 第 9 个库没有留下键，临时目录删除；测试网关的路由文件没有动。构建结果留在 A 的 `/tmp/portal-full`（日志在 `fulltest-portal.log`）。

### 2.5 测试中发现的问题

| # | 问题 | 处理 |
| --- | --- | --- |
| 1 | 两个 `.example` 不完整：代码里没有默认值的配置 59 项，dev 的样例少 12 项（`spring.redis.primary.*`、`spring.redis.secondary.*`、`excel.url`、`logging.cdr.url`、`upload.whitelist.source.dir`、`wx.user.headImagesPath`），prod 的样例少得更多；照样例配的新环境启动不了 | **已改**（2.6） |
| 2 | 三张代码直接用的表没有建表语句：`admin_login_challenge`、`admin_login_mfa_send_limit`（管理员登录的邮件验证码，设计文档说“部署必须先应用数据库脚本”，仓库里没有）、`sms_postpay_daily_usage`（后付费每日上限）；MFA 的 pepper 配置 `admin.login.mfa.pepper` 也不在样例里 | **已改**（2.6） |
| 3 | 多网关的中文名称直接写进 `.properties` 会乱码（Spring Boot 1.5 按 ISO-8859-1 读） | 已改：样例、《Portal路由页面多网关设计》、`docs/配置项说明.md` 改为 `\uXXXX` 写法 |
| 4 | `sms_file_info.rssid` 漏在建表语句里 | 已改（1.2） |
| 5 | `AdminResponse` 也有 `password` 字段：从来不赋值，返回的是空字符串，没有泄露 | 已加 `@JSONField(serialize = false)`，以后误赋值也不会返回 |
| 6 | 管理员登录的验证码发到管理员的**昵称**（`startChallenge(id, info.getNickname())`），而 MFA 设计文档写的是“账号用户名目前用作邮箱”，找回密码也是发到用户名 | **待确认**：昵称不是邮箱的管理员登录会被拒绝（“账号邮箱无效”） |
| 7 | 操作日志里重置密码的 `newPassword` 是明文（上一轮检查的 N6，这次在测试库里确认：3 条） | 待处理（N6） |

### 2.6 补齐的样例和建表语句

**样例**（`application-dev.properties.example`、`application-prod.properties.example`）：

- 两个样例都补上代码里没有默认值的配置：`spring.redis.primary.*`、`spring.redis.secondary.*`（`RedisConfig` 的两个连接）、`excel.url`、`logging.cdr.url`、`upload.whitelist.source.dir`、`wx.user.headImagesPath`，以及 MFA 的 `admin.login.mfa.pepper`（32 个字符以上）。
- prod 样例另外补上开发样例里有、它原来没有的 49 项：计费和监控的地址、短信网关、钉钉、项目路径、短信速率和上限、邮件、写路由文件的机器、CM Texter、SSIR、`spring.redis.password` 等。外部地址、主机、账号和密钥都是 `<填写>`；路径、速率等照开发样例。
- 检查：两个样例加上 `application.properties`，覆盖了代码里全部 58 项没有默认值的配置，没有重复的键；新加的行里没有真实的密钥。

**建表语句** `db/2026-12-10-mfa-postpay-tables.sql`：`admin_login_challenge`、`admin_login_mfa_send_limit`（管理员登录的邮件验证码）、`sms_postpay_daily_usage`（后付费每日用量）。都是 `CREATE TABLE IF NOT EXISTS`，库里已经有的不动。

在 A 的 MySQL 8 临时库上建表，再执行代码里的语句（参数换成值）：

| 检查 | 结果 |
| --- | --- |
| 同一管理员一分钟内第二次发验证码 | 不通过（`INSERT IGNORE` 0 行，条件 UPDATE 0 行） |
| 验证码输错 | `attempts` 加 1 |
| 输对 | 标记已用；再用一次不通过 |
| 已用的验证码再重发 | 不通过 |
| 后付费上限 1000：先受理 600，再受理 600 | 第一次通过，第二次不通过，用量 600 |
| 表已经存在时再执行建表语句 | 不影响已有的表 |

临时库已删除。

