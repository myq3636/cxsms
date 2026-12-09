# Portal 纳入 git 说明

> 日期：2026-12-09。优化清单第 16 项。`portal/` 原来被仓库根目录的 `.gitignore` 整个排除，Portal 的代码、页面、文档都没有版本记录。

## 1. 放在哪里

放在网关仓库（newsms）里，目录还是 `portal/`，和网关代码、文档一起提交、一起推送到 `cxsms`。根目录 `.gitignore` 放开了 `/portal/`。

## 2. 不进 git 的文件

| 文件 | 原因 |
| --- | --- |
| `quicklaunch-web/src/main/resources/config/application-*.properties`（prod、dev） | 有数据库、Redis、邮箱的密码，token 的 salt，各种 token、webhook。仓库里放同名的 `.example` |
| `quicklaunch-web/src/main/resources/config/thirdParty.properties` | 第三方登录的 app key。仓库里放 `.example` |
| `sms_portal.zip` | 以前的整份源码压缩包，里面也有带密码的配置文件 |
| `*/target/`、`.settings/`、`.classpath`、`.project` | 构建产物和 Eclipse 的工程文件 |

**新环境怎么配**：把 `config/` 下的三个 `.example` 复制成去掉 `.example` 的文件名，把 `<填写>` 换成真实的值。生成样例的规则：键名带 password、passwd、secret、token、salt、agents、app_key，或是 webhook 地址（`dd.url`、`default-url`、`notice.url`）的，值一律换成 `<填写>`；其他配置照原样。

## 3. 从代码里移到配置里的密钥

扫描源码时发现以下密钥写死在代码里，提交前移到了配置文件（真实值已经写进本地的 `application-prod.properties`、`application-dev.properties`，行为不变）：

| 原来在哪 | 现在的配置项 | 说明 |
| --- | --- | --- |
| `ThirdPartyLoginHelper.queryCMTemplate`：查 CM 模板时直接传入的 CM product token | `cm.template.token` | 启动时由新的 `ThirdPartySecretsConfig` 设给 `ThirdPartyLoginHelper` |
| `CMTemplateServiceImpl`：`@Value("${simulator.dd.url:<钉钉机器人地址>}")` | `cm.template.dd.url` | 写法改为 `${simulator.dd.url:${cm.template.dd.url:}}`：配了 `simulator.dd.url` 时仍用它，没配时用这一项，和原来的默认值一样 |
| `SimulatorSendMsgThread`：同上，但默认的是另一个机器人地址 | `simulator.dd.default-url` | `${simulator.dd.url:${simulator.dd.default-url:}}`。两处原来的默认地址不同，所以分成两项 |
| `DruidConfig`：`/druid` 监控页的登录名和密码写死为 `liugh` / `liugh` | `druid.console.username`、`druid.console.password` | 本地配置里仍是原来的值。没配密码时用一个每次启动随机生成的密码，也就是没人能用默认密码登录 |
| `MpGenerator`（MyBatis-Plus 代码生成器，只在开发时手工运行） | 环境变量 `MP_DB_PASSWORD` | 原来写死了一个数据库密码 |

注释里的钉钉 `access_token`（`RoutingInfoServiceImpl`、`OPRoutingInfoServiceImpl`）、CM 的 product token（`XmlGeneratorUtil`）、CM 账号 id（`ThirdPartyLoginHelper`）换成了 `<access_token>`、`<product token>`、`<account id>`、`<id>`。只改了注释，不影响运行。

**部署时**：服务器上如果用的是自己的一份 `application-prod.properties`，要加上 `cm.template.token`、`cm.template.dd.url`、`simulator.dd.default-url`、`druid.console.username`、`druid.console.password` 这几项，值和原来代码里的一样（本地的 `application-prod.properties` 里有）。不加的话：CM 模板查询没有 token；两个钉钉通知在没配 `simulator.dd.url` 时没有地址；`/druid` 监控页的密码是随机的，登不进去。

## 4. 提交前的检查

- 从三个真实配置文件里，取出所有密钥类配置的值（共 21 个，包括钉钉 URL 里的 token），逐个在要提交的 938 个文件里查找：一个都没有。
- 再按模式查找 `access_token=…`、`setPassword("…")`、`loginPassword", "…`：一处都没有。
- 改动的 9 个 Java 文件，在测试机 A 上用 JDK 17、`--release 8` 编译：73 个错误全部是 Lombok 生成的 `log`、getter、setter（项目的 Lombok 1.16.12 在 JDK 17 上不能运行），新加和改动的代码没有错误。

## 5. 之后

- 新增配置项时，带密钥的只写进真实文件，`.example` 里同时加一行 `<填写>`。
- 提交前留意不要把真实配置文件强制加进来（`git add -f`）。
- 仓库里的 Portal 代码包含这几天还没上线的改动：网关监控页面优化、止损改造、表结构与 SQL 改造。上线时以仓库里的版本为准。
- `app/` 下的备份文件（`desktop.js.2020…`、`*.html.new` 等）这次照原样提交了，按优化清单第 19 项再移出去。
