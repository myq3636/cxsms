# Portal 安全与性能改造说明

> 日期：2026-12-10。对应第二轮代码检查的清单（S 是安全，P 是性能，R 是可靠性），按 S1 → S2 → S6 → S5 → P2 → P1 → S7 → S3/S4 的顺序做。另外补了检查中发现的 S10、S11（S11 在 2026-12-10 第二次提交），之后做了 S8（第三次提交）。
> 代码里的注释会引用本文的编号，例如 `docs/Portal安全与性能改造说明.md S1`。

## 0. 总览

| # | 问题 | 结果 |
| --- | --- | --- |
| S1 | token 可以伪造：JWT 用用户名做签名密钥 | 已改：密钥改为 服务端密钥 + 用户名，服务端密钥取配置项 `jwt.secret` |
| S2 | 免登录标记 `Constant.isPass` 是所有请求共用的静态变量 | 已改：改为当前请求的属性 |
| S6 | fastjson 1.2.39 有公开的远程代码执行漏洞 | 已改：升级到 1.2.83，并开启 safeMode |
| S5 | 上传时用原始文件名拼保存路径，文件名带 `../` 能写到上传目录以外 | 已改：37 处都只取文件名本身 |
| P2 | 原来以为 `BakCdrStatisticsSchedulerTask` 和正式任务重复 | **不是重复**，两份都要留。只加了说明注释 |
| P1 | 刷新文件短信的状态时，每行查两次 `cdr`，`InMsgID` 也没有索引 | 已改：一页一次批量查询，加了前缀索引 |
| S7 | Shiro 1.4.0 有公开的鉴权绕过漏洞 | 已改：升级到 1.13.0，加上 `InvalidRequestFilter` |
| S3 | 密码明文存储、明文比对 | 已改：PBKDF2 哈希，旧密码在登录成功时自动转换 |
| S4 | 管理员列表、登录结果、用户列表的返回里有密码 | 已改：任何 JSON 返回都不再带密码 |
| S10 | 新发现：已注册账号可以重新申请注册验证码，验证码会覆盖原密码 | 已改：已注册的账号不再发验证码 |
| S11 | 新发现：52 个接口标了 `@Pass`（免登录），其中有删除管理员、审批、改资料、上传版本这类管理操作；鉴权链还有两个漏洞：免登录接口上的 token 不校验，要登录的接口带一个错误的 token 也会执行 | 已改：33 个接口改为要登录，5 个外部回调加来源限制，鉴权链修好。见第 10 节 |
| S8 | 跨域：`JWTFilter` 对任何网站都写回允许跨域；几个下载接口手写 `Allow-Origin: *` | 已改：只允许配置项 `cors.allowed-origins` 里的网站，正式环境默认不允许跨域。见第 11 节 |

**编译检查**：改动和新增的 33 个 Java 文件，在测试机 A 上用 JDK 17 `--release 8`、fastjson 1.2.83、Shiro 1.13.0 的依赖编译，133 个错误全部是原来就有的：131 个是 Lombok 生成的 `log`、getter、setter（项目的 Lombok 1.16.12 在 JDK 17 上不能运行），2 个是 `FileUtil` 用的 `sun.misc.BASE64`。新加和改动的代码没有错误。正式打包要在 JDK 8 上整体构建（见第 11 节）。S11 另外编译了改动的 8 个 Java 文件，36 个错误也全部是这两类。

## 1. S1：token 的签名密钥

**问题**：`JWTUtil.sign(id, username)` 用**用户名**作为 HMAC 密钥签 token，校验时也一样。用户名不是秘密，知道一个管理员的用户名和 id（自增数字），就能自己签出有效 token，以他的身份调所有接口。配置文件里有个 `token-random-salt=liugh@123`，但代码没用它，而且这是开源模板的默认值。

**改动**：

- `JWTUtil`：密钥改为 `服务端密钥 + ":" + 用户名`。服务端密钥由 `setServerSecret()` 设置：不到 32 个字符或为空时，用每次启动随机生成的值。
- 新增 `config/JwtSecretConfig`：启动时读配置 `jwt.secret` 交给 `JWTUtil`；没配时记一条 WARN。
- 本地的 `application-prod.properties`、`application-dev.properties` 加了随机生成的 `jwt.secret`，两个 `.example` 里是 `<填写，32 个字符以上的随机串>`。配置项已写入网关仓库 `docs/配置项说明.md` 6.10。
- `token-random-salt` 没有用，保持原样。

**验证**（A 上，用改后的 `JWTUtil`）：

| 情形 | 结果 |
| --- | --- |
| 按原来的方式（只用用户名）伪造的 token | 拒绝 |
| 新签的 token | 通过 |
| 新签的 token 换成另一个用户名校验 | 拒绝 |
| 换了 `jwt.secret` 后校验之前的 token | 拒绝 |

**影响**：上线后原来的 token 全部失效，所有人要重新登录一次。没配 `jwt.secret` 时功能正常，但每次重启 Portal 都要重新登录。

## 2. S2：免登录标记

**问题**：`Constant.isPass` 是全局静态变量。`JWTFilter` 遇到 `@Pass` 接口就设为 true，要等 `AspectApiImpl` 在某个控制器方法执行时才改回 false。这期间到达的其他请求，在 `MyRealm` 里看到 true 就不校验 token 直接放行。并发时，带任意 `Authorization` 头的请求都可能混进来。

**改动**：

- `Constant`：删掉 `isPass`，换成请求属性名 `PASS_ATTRIBUTE = "com.liugh.pass"`。
- `JWTFilter`：两处 `isPass = true` 改为 `request.setAttribute(Constant.PASS_ATTRIBUTE, Boolean.TRUE)`，只影响当前请求。
- `MyRealm`：从当前请求（`RequestContextHolder`）读这个属性。顺带删掉了每个请求都打印 URL 的两行 `System.out.println`。（S11 又改了：`MyRealm` 不再看这个属性，免登录接口上的 token 也照常校验，见第 10 节。）
- `AspectApiImpl`：删掉复位 `isPass` 的代码。

## 3. S6：fastjson

**问题**：fastjson 1.2.39 有公开的 autoType 远程代码执行漏洞。Portal 用它解析所有请求体，构造一个带 `@type` 的请求体就可能在服务器上执行代码。

**改动**：

- `pom.xml`：`fastjson.version` 改为 1.2.83（1.x 的最后一个修复版本，接口不变）。
- `HttpMessageConverterConfig`：静态块里 `ParserConfig.getGlobalInstance().setSafeMode(true)`，完全关闭 autoType。Portal 自己的代码不依赖 `@type`。

**验证**（A 上，1.2.83 加 safeMode）：普通 JSON 正常解析；带 `@type` 的请求体被拒绝（`safeMode not support autoType`）。网关监控的 25 项测试换 1.2.83 后全部通过。

## 4. S5：上传文件名

**问题**：上传接口用 `getOriginalFilename()` 拼保存路径。文件名是客户端给的，带 `../` 就能写到上传目录以外，例如覆盖网关的 `cm.cfg`。

**改动**：

- `FileUtil.safeFileName(original)`：只取最后一个 `/` 或 `\` 之后的部分，去掉控制字符；为空、`.` 或 `..` 时返回 `upload`。
- 12 个文件里 37 处 `getOriginalFilename()` 都套上它：`ThirdPartyLoginHelper`，以及 ContentBlacklist、ContentWhite、OPRouting、SmsCdrInfo、SenderWhitelist、VersionInfo、SenderBlacklist、Message、Whitelist 这几个 ServiceImpl，`AdminController`、`ResourceController`。
- `QuotationServiceImpl` 用客户名拼文件名（`客户名_routingInfo.cfg`），也套上了。

**验证**：`../../usr/local/a2p/conf/cm.cfg` 变成 `cm.cfg`，`..` 变成 `upload`。

正常的文件名（不带路径）结果和原来一样，上传后保存的文件名不变。

## 5. P2：`BakCdrStatisticsSchedulerTask` 不是重复的任务

检查清单里原来写的是“同样的统计任务有两份在跑，可以停掉 Bak 那份”。看了代码后**这个判断是错的**，两份做的事不一样：

| 任务 | 做什么 |
| --- | --- |
| `CdrStatisticsSchedulerTask` | 统计文件短信的状态。状态来自网关推送的 DR（`ReportController.updateDRStatus`） |
| `BakCdrStatisticsSchedulerTask` | 轮询最近 2 小时的 `cdr`，给**没有收到 DR 推送**的行补上状态 |

停掉 Bak，没收到 DR 推送的行会一直停在“已发送”。所以没有停，只在类上加了注释，说明名字带 Bak 但不是遗留代码。

## 6. P1：文件短信状态的 CDR 查询

**问题**：`AsyncService.doUpdateCdrStatus` 和 `BakCdrStatisticsSchedulerTask.updateSMSCdrStatus` 对每一行分别按 `InMsgID` 查 `OUT_SUBMIT`、`OUT_DELI_REP` 两次 `cdr`。一页 100 行就是 200 次查询。`InMsgID` 是 `VARCHAR(1024)`，没有索引，每次都扫全表。

**改动**：

- `CdrMapper.selectByInMsgIds(type, ids)`：`SELECT ID, InMsgID, StatusCode FROM cdr WHERE CDRType = ? AND InMsgID IN (...)`。故意不加 `ORDER BY ID`：加了以后 MySQL 选择按主键扫描，不用新索引。
- `CdrServiceImpl.findByInMsgIds(type, ids)`：每 500 个一批，同一个 `InMsgID` 有多行时取 ID 最小的一行，和原来单查取第一行的结果一样。
- 两处调用改为：先收集一页的 `InMsgID`，再各调一次 `OUT_SUBMIT`、`OUT_DELI_REP`。一页从 200 次查询变成 2 次。
- 索引：`INDEX idx_cdr_inmsgid (InMsgID(64), CDRType)`（前缀 64 个字符）。已加到 `CdrMapper.xml` 的建表语句、`db/2026-12-09-cdr-tables-schema.sql`，以及 `db/2026-12-09-cdr-tables-migrate.sql` 的 1A 步骤，第 5 步多了一条对应的 EXPLAIN。

**验证**（A 上的临时库，测试完已删除）：

- 同一批数据上，批量查询的结果和原来逐行查询的结果一致。
- 1,536 行数据的 EXPLAIN：`type=range`，`key=idx_cdr_inmsgid`。

**没改的**：每处理一页还会把整个文件重新统计一次；2 小时、3 小时、1 天三个刷新方法几乎一样，各有一份。这两点放在 P3。

## 7. S7：Shiro

**问题**：Shiro 1.4.0 有多个公开的鉴权绕过漏洞（CVE-2020-1957、CVE-2020-11989、CVE-2020-13933 等）。构造 `;`、`..`、编码过的 `/` 这类路径，可以让 Shiro 和 Spring 对路径的理解不一致，从而绕过登录检查。

**改动**：

- `pom.xml`：`shiro-spring.version` 改为 1.13.0（1.x 的最新版本，接口和 1.4 兼容）。
- `ShiroConfig`：注册 `InvalidRequestFilter`，拒绝带分号、反斜杠、`..` 等的请求；`setBlockNonAscii(false)`，因为下载路径里有中文文件名。

**验证**（A 上，Shiro 1.13.0 的依赖）：`shiro` 包下的 6 个类编译没有错误。`InvalidRequestFilter` 对以下路径的判断：

| 路径 | 结果 |
| --- | --- |
| `/api/v1/admin/customer/list` | 放行 |
| `/api/v1/download/名单.xlsx` | 放行 |
| `/api/v1/admin/x;/../client/y` | 拒绝 |
| `/api/v1/admin/../druid/index.html` | 拒绝 |
| `/api/v1/admin/%2e%2e/x` | 拒绝 |
| `/api/v1/admin\\x` | 拒绝 |

**看到但没改的**：

- `ShiroConfig` 的过滤规则放在 `HashMap` 里，规则的先后顺序不确定。Shiro 按先后匹配，所以 swagger、druid 的 `anon` 规则可能不生效。改成 `LinkedHashMap` 会让 swagger 真的变成免登录，所以先不动。
- 正式 Portal 有没有用 swagger 页面，需要确认后再决定。

## 8. S3：密码哈希

**问题**：管理员（`admin_info`）、客户端用户（`user_info`）的密码明文存储、明文比对。数据库或备份一旦泄露，所有密码直接可见。

### 8.1 做法

新增 `util/PasswordUtil`，用 JDK 自带的 PBKDF2-HMAC-SHA256，不增加依赖：

- 存储格式：`pbkdf2$迭代次数$盐$哈希`，迭代 120,000 次，盐 16 字节，哈希 32 字节，Base64 编码，共 83 个字符。
- `matches(输入, 存储值)`：存储值是哈希就按哈希比对；不是（原来的明文）就按明文比对。两种都是固定时间比较。
- `forStorage(明文)`：哈希开启时返回哈希，否则原样返回明文。
- **自动转换**：管理员、客户端用户用明文密码登录成功时，立即改存哈希。没登录过的账号保持明文，直到下次登录或重置密码。

改动的地方：

| 位置 | 改动 |
| --- | --- |
| 管理员登录 `checkAccountAndPasswd` | 用 `matches` 比对，成功后转换 |
| 管理员注册 `register` | 用 `matches` 比对验证码；新密码按 `forStorage` 存 |
| 发注册验证码 `sendsms` | 验证码按 `forStorage` 存（验证码和密码存在同一列，见 8.3） |
| 管理员重置密码 `resetPassword` | 新密码按 `forStorage` 存 |
| 客户端登录 `UserServiceImpl.login` | 用 `matches` 比对，成功后转换；只用 mac 登录时自动建的账号，密码按 `forStorage` 存 |
| 客户端注册、重置密码、`updatePwd`（管理员给用户改密码） | 按 `forStorage` 存 |

### 8.2 密码列的长度

哈希有 83 个字符。如果密码列比这短，写入时会被截断（或在严格模式下报错），账号就再也登不上。所以：

- 新增 `config/PasswordColumnConfig`：启动时查 `information_schema`，`admin_info.password` 和 `user_info.password` 都至少 100 个字符宽时才开启哈希，日志写 `password hashing on`。
- 不够宽时不开启，密码照旧明文存储，并记一条 ERROR，提示先执行 `db/2026-12-10-password-columns.sql`。
- 这样即使没先改表就上线，也不会把账号锁死。

`db/2026-12-10-password-columns.sql`：

1. 查看两列现在的定义。
2. 对不足 128 宽的列，生成 `ALTER TABLE ... MODIFY password VARCHAR(128)` 语句。生成的语句保留原来的字符集、NULL / NOT NULL、默认值和注释，照着执行即可。
3. 注释里有一条查询，可以看已经转换了多少账号。

在 A 的临时库上测试过：一个 `VARCHAR(32) NOT NULL DEFAULT '' COMMENT '密码'` 的列生成了正确的 ALTER，执行后变为 `varchar(128)`，其他属性不变，已有数据不变；已经是 255 宽的列没有生成语句。临时库已删除。

### 8.3 注册验证码

管理员注册时，`sendsms` 把短信验证码写在 `admin_info.password` 里，`register` 再拿用户填的验证码和它比对。这个流程保留不变：验证码同样按 `forStorage` 存、按 `matches` 比对，所以开启哈希后注册照常可用。

登录用的二次验证（MFA，`AdminLoginMfaService`）把验证码放在别处，不受影响。

### 8.4 验证

在 A 上测试 `PasswordUtil`：

| 情形 | 结果 |
| --- | --- |
| 哈希长度 | 83 |
| 正确密码 / 错误密码 | 通过 / 拒绝 |
| 同一密码哈希两次 | 两个结果不同（盐不同），都能通过 |
| 明文存储值：正确 / 错误 / 存储值为空 | 通过 / 拒绝 / 拒绝 |
| 哈希关闭时 `forStorage` | 原样返回明文 |
| 哈希开启时验证码 `123456` 存入后比对 | 通过 |
| 损坏的哈希值 | 拒绝，不抛异常 |
| 一次比对的耗时 | 约 110 毫秒 |

110 毫秒只在登录、注册时发生一次，可以接受；同时让暴力破解变慢。

### 8.5 回退

如果回退到旧版 Portal，已经转换成哈希的账号用旧代码登不上（旧代码按明文比对），要走“忘记密码”重置。密码列保持 128 宽即可，不用改回。

## 9. S4：返回结果里的密码，以及 S10

### 9.1 S4

**问题**：

- 超级管理员查管理员列表时，`AdminInfoServiceImpl.showAdminList` 把每个管理员的密码放在返回结果里（`res.setPassword(user.getPassword())`），页面上直接显示。
- 登录验证通过后返回的 `adminInfo` 也带密码。
- 客户端用户列表（`UserInfoMapper` 的几个查询）也查出了密码。

**改动**：

- `AdminInfo`、`UserInfo` 的 `password` 字段加 `@JSONField(serialize = false)`。Portal 的返回都由 fastjson 输出，所以任何接口都不会再带密码。读请求、写数据库不受影响。
- 删掉 `showAdminList` 里的 `res.setPassword(...)`；`verifyAdminLogin` 返回前把 `password` 置空。
- 页面：`super-admin.js`、`super-admin-noc.js` 的密码列显示 `******`。`user.js` 重置密码的输入框原来预填旧密码，现在是空的，要输入新密码。

检查过 Redis：用的是字符串序列化，没有把 `AdminInfo`、`UserInfo` 转成 JSON 存起来再读回，加注解不影响缓存。

### 9.2 S10：注册验证码覆盖已有账号的密码（新发现）

**问题**：`/admin/admin/send/sms` 是免登录接口。给一个**已经存在**的用户名申请验证码，原来的代码会把验证码写进这个账号的密码列，原密码被覆盖。验证码发到请求里填的手机号上，所以任何人都能：

1. 给别人的用户名申请验证码，发到自己的手机。
2. 收到验证码后用它注册，或直接用它登录。

结果就是接管这个账号。即使没有恶意，这样也会让原账号登不上。

**改动**：已经完成注册的账号，不再发验证码，返回“用户名已存在”。完成注册的判断：有昵称或头像，或者状态、角色不是 0。只发过验证码、还没完成注册的账号照常可以重发。

## 10. S11：免登录接口与鉴权链

### 10.1 问题

检查 `@Pass` 接口时，发现三个问题：

1. **免登录的接口太多**：52 个接口标了 `@Pass`。其中有删除、审批管理员，改资料，上传、删除客户端安装包，启停模拟器，导出 CDR 等，不登录就能调用。
2. **免登录接口上的 token 不校验**：请求带了 `Authorization` 头时，`MyRealm` 看到“免登录”就直接放行，不验签名。接着 `JWTFilter.setUserBean` 从这个 token 里取出用户 id，查出那个管理员，当作当前用户。所以 `/admin/admin/save` 这类“免登录又用当前用户”的接口，带一个写着别人 id 的 token，就能以他的身份操作。S1 改了签名也挡不住，因为这里根本不验签。
3. **要登录的接口，带一个错误的 token 也会执行**：`JWTFilter.isAccessAllowed` 在 token 校验失败时写出“未登录”的响应，但仍返回 true，请求继续进到控制器。
   - 用当前用户（`@CurrentUser`）的接口因为拿不到用户而报错，没有执行。
   - 不用当前用户的接口照常执行。例如 `/admin/user/updatePwd`（改任意客户端用户的密码）、`/admin/unit/delete`、`/admin/simulator/update`、`/admin/simulator/status/update`、`/admin/routing2/*` 的几个查询，请求头里写 `Authorization: x` 就能调用。
   - 不带 `Authorization` 头的请求会被拦住，所以平时看不出来。

### 10.2 改动

**鉴权链**（`JWTFilter`、`MyRealm`）：

- `MyRealm`：去掉“免登录就不校验”的分支，token 一律校验签名。
- `JWTFilter.isAccessAllowed`：token 校验失败时，
  - 免登录接口：继续执行，但当前用户为空（`new AdminInfo()`），和不带 token 时一样。这样登录页上残留的过期 token 不影响登录。
  - 其他接口：返回“未登录”，**并停止**，不再进控制器。另外覆盖了 `onAccessDenied`，直接返回 false（响应已经写过了）。
- `verificationPassAnnotation`：免登录接口带 token 时，不再在这里调一次 `super.preHandle`，交给后面统一校验（原来同一个 token 会校验两次）。
- 用户的查找：`/client/` 下按客户端用户查，其他地址一律按管理员查。原来只认 `/admin/` 和 `/client/`，`/resource`、`/thumbnail` 等地址查不到用户，全靠上面第 3 个漏洞才能调用；现在管理员登录后可以正常调用。`setUserBean` 也按同样的规则，顺带删掉了 3 行 `System.out.println`。
- 管理员或用户已被删除时（查不到），按校验失败处理，原来会抛空指针。

**33 个接口去掉 `@Pass`**，改为要登录：

| 类别 | 接口（前缀 `/api/v1`） | 调用方 |
| --- | --- | --- |
| 页面在用，14 个 | `/admin/admin/confirm`、`/admin/admin/delete`、`/admin/admin/save`、`/admin/admin/info`、`/admin/vendorrp/delete`、`/admin/message/delete`、`/admin/monitor/cmtemplate/sync`、`/admin/user/infoList`、`/admin/user/group`、`/admin/code/list`、`/admin/app/clickinfo`、`/admin/user/excel`、`/admin/sms/download`、`/admin/detailcdrbycondition/download` | 超级管理员页、个人资料、通道 RP、历史消息、CM 模板、用户、用户分组、日报、首页、各报表和下载页。这些页面都带 token：`xadmin.js` 有全局的 `beforeSend`，各请求里也写了 `Authorization` |
| 没有调用方，19 个 | `/admin/version/upload`、`/admin/version/delete`、`/admin/message/create`、`/admin/template/active`、`/admin/failcdr/download`、`/admin/sms/customer/download`、`/admin/routing/showRoutingCompare`，模拟器的 `/admin/monitor/update`、`simulator/status`、`simulator/reset`、`simulator/reset/country`、`reset/gap`、`msgcount/query`、`outmsgcount/query`、`portalmsgcount/query`、`msgcountrycount/query`、`rate/query`、`rate/chart`、`query/gap` | `app/` 的页面、网关代码、A 和 B 的网关配置、A 上的模拟器目录里都没有找到调用 |

`/admin/message/create` 的当前用户参数原来是 `UserInfo`，但 `/admin/` 下注入的是 `AdminInfo`，参数类型对不上，这个接口原来不能正常调用。改为 `AdminInfo`（方法里没有用到它）。

**保留免登录的 19 个**：

| 类别 | 接口 |
| --- | --- |
| 管理员登录前，8 个 | `/admin/admin/login`、`login/verify`、`login/resend`、`register`、`send/sms`、`forgetpassword`、`resetpwd`（要有邮件里 5 分钟有效的短码），以及 `logout`（token 过期了也能退出；方法里没有副作用） |
| 客户端 App，5 个 | `/client/user/login`、`/client/user/register`、`/client/user/forgetpassword`、`/client/version/query`、`/client/update`（后两个是查版本，只读） |
| 采集程序，1 个 | `/gw/metrics/ingest`（有签名校验） |
| 外部回调，5 个 | `/admin/user/report`、`/admin/message/delivery`（DR 推送，更新文件短信的状态）、`/admin/codapp/receive`（COD 消息）、`/admin/monitor/cmtemplate/status`（CM 模板的质量分）、`/admin/monitor/keepalive`（模拟器心跳） |

**外部回调的来源限制**：新增 `config/CallbackSourceConfig`，给上面 5 个回调接口加一个过滤器。

| 配置项 | 默认 | 作用 |
| --- | --- | --- |
| `callback.allowed-sources` | 空 | 允许的来源：IP（IPv4、IPv6）或 IPv4 网段（如 `172.19.4.0/24`），逗号分隔。**为空时对所有来源开放，和原来一样**，启动时记一条 WARN。写错（不是地址、网段位数超范围、写了域名）时 Portal 启动失败，不会悄悄放开 |
| `callback.source-header` | 空 | Portal 在 nginx 等代理后面时，填代理写入的来源地址头，例如 `X-Real-IP`；`X-Forwarded-For` 取第一个地址。为空时取连接的地址。这个头必须由代理覆盖写入，否则调用方可以自己伪造 |

不在列表里的来源返回 403 `{"code":403,"msg":"source not allowed"}`，并记一条 WARN，写明来源地址和连接地址，方便补配置。配置项已写入网关仓库 `docs/配置项说明.md` 6.10，两个 `.example` 和本地的真实配置文件都加了（值为空）。

### 10.3 验证（A 上）

**鉴权链**：用改后的 `JWTFilter`、`MyRealm` 和 Shiro 1.13.0 搭了一条和正式环境一样的过滤链（`/**` 走 `jwt`），管理员查询换成一个只认 id 7（alice）的替身，同一组请求分别跑改前（HEAD）和改后的代码：

| 请求 | 改前 | 改后 |
| --- | --- | --- |
| 要登录的接口，不带 token | 拦住 | 拦住 |
| 要登录的接口，`Authorization: garbage` | **进入控制器** | 拦住 |
| 要登录的接口，按旧方式（只用用户名）伪造的 token | **进入控制器** | 拦住 |
| 要登录的接口，有效 token | 进入，当前用户 alice | 进入，当前用户 alice |
| `/resource`，有效的管理员 token | 进入，没有当前用户 | 进入，当前用户 alice |
| 免登录接口，不带 token | 进入，当前用户为空 | 进入，当前用户为空 |
| 免登录接口，伪造的 token | **进入，当前用户 alice** | 进入，当前用户为空 |
| 免登录接口，`Authorization: garbage` | 进入，没有当前用户 | 进入，当前用户为空 |
| 免登录接口，有效 token | 进入，当前用户 alice | 进入，当前用户 alice |

**来源限制**（规则 `172.19.4.0/24, 10.1.2.3, 2001:db8::1`）：

| 来源 | 结果 |
| --- | --- |
| `172.19.4.38`、`10.1.2.3`、`2001:db8::1`、`::ffff:172.19.4.9` | 放行 |
| `172.19.5.1`、`10.1.2.4`、`2001:db8::2`、域名、空 | 403 |
| 规则为空 | 全部放行 |
| 规则写成 `300.1.1.1`、`1.2.3.0/33`、`host.name` | 启动时报错 |
| `X-Real-IP: 172.19.4.38`（连接来自 127.0.0.1） | 放行 |
| `X-Real-IP: 8.8.8.8`；或配了 `X-Real-IP` 但请求里没有这个头 | 403 |
| `X-Forwarded-For: 10.1.2.3, 9.9.9.9` | 放行（取第一个） |

**编译**：改动的 8 个 Java 文件编译出 36 个错误，全部是原来就有的 Lombok、`sun.misc` 两类。

### 10.4 上线以后要留意

- 如果有页面以外的脚本或工具在调用那 33 个接口，会收到“未登录”。Portal 的日志里能看到请求地址，确认后可以让它带 token，或者把那个接口加回 `@Pass`（再按 10.2 的方式加来源限制）。
- 外部回调先不配 `callback.allowed-sources`，行为和原来一样。确认了调用方的地址后再配上：推 DR 的网关或 CM、COD、模拟器。配好以后看日志里有没有 `callback ... refused`。

## 11. S8：跨域

### 11.1 问题

浏览器默认不允许 A 网站的页面读取 B 网站接口的返回，除非 B 在响应头里声明允许（CORS）。Portal 原来对所有网站都放开：

| 位置 | 原来的写法 | 实际效果 |
| --- | --- | --- |
| `JWTFilter.preHandle`（所有请求） | 请求的 `Origin` 原样写回 `Access-Control-Allow-Origin`，请求的 `Access-Control-Request-Headers` 原样写回允许的请求头 | 任何网站的页面都能调 Portal 的接口并读到返回 |
| `CorsConfig` | 构建了“允许所有来源、允许带凭证”的配置 | 不起作用：配置没有注册到 `CorsFilter` 上，是无效代码 |
| `AdminController` 的 4 个下载方法（`downloadZip`、`downloadFailedCDRZip`、`downloadCustomerZip`、`downloadDetailCDRZip`），`IOtools.downloadFile` | 手写 `Allow-Origin: *`，同时 `Allow-Credentials: true` | 页面用 `Authorization` 头带 token、不带 cookie 时，浏览器接受 `*`，所以这几个接口同样对所有网站开放 |

**风险**：Portal 的 token 放在页面自己的 localStorage 里，由页面写进请求头，浏览器不会自动带上。所以别的网站拿不到用户的 token，只能调免登录接口，这些接口本来谁都能直接调。剩下的风险是：

- Portal 只在内网能访问时，员工在内网打开的恶意网页可以借浏览器访问 Portal 的免登录接口，并读到返回。
- 以后如果改成 cookie 登录，这个设置会立刻变成严重漏洞。

### 11.2 改动

- 新增 `shiro/CorsSupport`：跨域头统一在这里写。只有请求的 `Origin` 在允许列表里时，才写 `Access-Control-Allow-Origin`（写回这个 Origin）、`Vary: Origin`、允许的方法，以及请求要求的请求头；不在列表里时什么都不写，浏览器就会拦下返回。和原来一样，不发 `Allow-Credentials`。
  - 比较时不区分大小写，忽略末尾的 `/`。
- `CorsConfig` 改写：读配置项 `cors.allowed-origins` 交给 `CorsSupport`，启动时在日志里写明当前允许哪些网站。原来那个不起作用的 `CorsFilter` 删掉。
- `JWTFilter.preHandle`：原来的三行写回改为 `CorsSupport.apply(...)`。预检请求（OPTIONS）照旧直接返回 200，只是不在列表里的网站拿不到跨域头。
- `AdminController` 4 处、`IOtools` 1 处手写的跨域头删掉。`IOtools.downloadFile` 先调了 `response.reset()`，会清掉 `JWTFilter` 写好的头，所以 reset 之后再调一次 `CorsSupport.apply`。这个方法目前没有调用方，这样以后有人用它时行为也一致。

| 配置项 | 默认 | 作用 |
| --- | --- | --- |
| `cors.allowed-origins` | 空：不允许任何网站跨域，只有 Portal 自己地址上的页面能调用 | 允许跨域调用的网站，`协议://域名[:端口]`，逗号分隔；`*` 表示所有网站（等于原来的行为，可以用来回退） |

- 正式环境（`application-prod.properties`）留空：页面和接口在同一个地址（`xadmin.js` 的 `globalHost = ''`），不需要跨域。
- 开发环境（`application-dev.properties`）配成 `*`：本地页面可能在别的端口上（例如页面里残留的 `localhost:8081`），保持原来的行为。

### 11.3 验证（A 上）

用改前和改后的 `JWTFilter` 跑同一组请求（地址 `/api/v1/admin/admin/login`，带 `Access-Control-Request-Headers: authorization,content-type`），看返回的 `Access-Control-Allow-Origin`：

| 请求 | 改前 | 改后，配置为空 | 改后，`http://localhost:8081, https://Portal.example.com/` | 改后，`*` |
| --- | --- | --- | --- | --- |
| 同一地址（没有 Origin） | 写一个空值 | 不写 | 不写 | 不写 |
| 别的网站 `https://evil.example.net` | 写回 | 不写 | 不写 | 写回 |
| 别的网站，预检请求 | 200，写回 | 200，不写 | 200，不写 | 200，写回 |
| `http://localhost:8081` | 写回 | 不写 | 写回 | 写回 |
| `https://portal.example.com`，预检请求 | 200，写回 | 200，不写 | 200，写回（大小写、末尾 `/` 不影响） | 200，写回 |

允许的网站同时拿到 `Access-Control-Allow-Headers: authorization,content-type`。改前“同一地址”写的是空值，测试用的模拟响应不接受空值，所以这一格是按代码推断的，Tomcat 会照样写出。

**编译**：改动的 5 个 Java 文件编译出 29 个错误，全部是原来就有的 Lombok、`sun.misc` 两类。

### 11.4 上线以后要留意

- 如果有别的地址上的页面在调 Portal（另一个域名的管理页、嵌在别的系统里的页面），浏览器会拦下返回，页面控制台里能看到 CORS 错误。把它的地址加进 `cors.allowed-origins`，重启 Portal 即可。
- 临时回退：配成 `*`，行为和原来一样。

## 12. 部署

1. **构建**：在 JDK 8 上整体构建（`mvn package`）。会下载 fastjson 1.2.83、Shiro 1.13.0 的依赖。本地没有 JDK，A 上的 JDK 17 跑不了 Lombok 1.16.12，这次只做了单文件编译检查，没有打出完整的包。
2. **配置**：服务器上的 `application-prod.properties` 加 `jwt.secret`（32 个字符以上的随机串，本地的真实配置文件里有一个现成的）；加 `callback.allowed-sources=`、`callback.source-header=`，先留空（S11，第 10.4 节）；加 `cors.allowed-origins=`，留空（S8，第 11 节）。
3. **数据库**：
   - 执行 `db/2026-12-10-password-columns.sql`，按它生成的 ALTER 加宽两个密码列。要在新 Portal 启动前做；如果启动后才做，再重启一次 Portal。
   - `cdr` 的 `idx_cdr_inmsgid` 索引：已经包含在 `db/2026-12-09-cdr-tables-migrate.sql` 第 1 步里。如果 `cdr` 的迁移已经做过，单独执行 `ALTER TABLE cdr ADD INDEX idx_cdr_inmsgid (InMsgID(64), CDRType);`。
4. **启动后检查**：
   - 日志里有 `password hashing on`，没有 `jwt.secret` 的 WARN。
   - 用一个管理员登录，再查 `admin_info`，这个账号的密码应以 `pbkdf2$` 开头。
   - 打开超级管理员的管理员列表，密码列显示 `******`。
   - 不登录访问 `/api/v1/admin/admin/info`，应返回“未登录”；登录后各页面照常可用（S11）。
   - 日志里有 `cors.allowed-origins empty`；页面照常可用，浏览器控制台没有 CORS 错误（S8）。
5. **通知用户**：上线后所有人要重新登录一次（S1）。

## 13. 还没做的

| # | 问题 | 建议 |
| --- | --- | --- |
| S9 | Spring Boot 1.5.1、Guava 17/18 等依赖太旧（MySQL 驱动已在 2026-12-10 换成 Connector/J 8.0.33，见《Portal支持MySQL8说明》） | 工作量和风险都大，单独规划 |
| P3 | 文件短信状态刷新：按页号翻页，每页都重新 `count`；每处理一页就把整个文件重新统计一遍；2 小时、3 小时、1 天三个方法几乎一样 | 合成一个方法，按 id 翻页，整个文件处理完再统计一次 |
| R1 | 空的 `catch`：3 处什么都不写，7 处只有注释，CDR 状态刷新出错完全没有记录（例如上面三个刷新方法） | 至少记一条 WARN |
| R2 | 68 处 `System.out.print`、74 处 `printStackTrace()` | 改为 logger |
| R3 | 17 处 SQL 用字符串拼接（`where("batch=" + …)` 等） | 目前拼进去的都是数据库里的值，改成参数 |
| — | `ShiroConfig` 的过滤规则用 `HashMap`，顺序不确定；swagger 的 `anon` 可能不生效 | 先确认正式环境是否需要 swagger（第 7 节） |
| — | 外部回调的调用方和地址 | 确认后配 `callback.allowed-sources`（第 10.4 节） |
| — | 页面里残留写死的地址：`self-info.js` 的 `http://localhost:8081`、`user.js` 的 `http://47.244.51.143:8080` | 改成 `globalHost` 或相对地址。这两处（保存个人资料、重置用户密码）在正式环境下发往别的地址，不是当前的 Portal |
| — | `FileUtil` 用 `sun.misc.BASE64Encoder/Decoder`，JDK 9 以上编译不过 | 换成 `java.util.Base64`，结果一样 |
| — | 原来的检查清单建议用 BCrypt，实际用的是 PBKDF2 | JDK 自带，不增加依赖，安全性相当 |
