# Portal 测试环境说明

> 日期：2026-12-10。测试机 A 上长期运行的一套完整 Portal（不是预览服务），用来在浏览器里试用最新代码。只在本机监听，通过 SSH 隧道访问；不连计费系统，不同步客户、国家信息，不往外发任何东西。

## 1. 怎么访问

```bash
ssh -L 19531:127.0.0.1:19531 root@8.219.93.186
# 浏览器打开 http://localhost:19531/
```

账号在 A 的 `/usr/local/portal-test/accounts.txt`（只有 root 能读），在 Claude Code 里可以用 `! ssh root@8.219.93.186 cat /usr/local/portal-test/accounts.txt` 查看：

| 账号 | 角色 |
| --- | --- |
| `admin@test.local` | 超级管理员（role 1），可以改路由 |
| `ops@test.local` | 普通管理员（role 0） |

管理员登录的邮件验证码（二次验证）已关闭（`admin.login.mfa.enabled=false`），输入用户名和密码就能进入。密码是部署时随机生成的；第一次登录后数据库里转成哈希。

## 2. 组成

全部在 A 的 `/usr/local/portal-test/`：

| 部分 | 说明 |
| --- | --- |
| `app/` | Portal（`quicklaunch-web.jar` 解开），JDK 8（`/usr/local/java/jdk1.8.0_481`）运行，监听 `127.0.0.1:19530`，配置文件 `--spring.profiles.active=test` |
| `config/application-test.properties` | 配置（不含密钥） |
| `secrets.env` | 数据库、Redis 的密码，JWT、MFA pepper、Druid 控制台的随机密钥（只有 root 能读），`start.sh` 读入环境变量 |
| `web/` | 页面（仓库的 `portal/app`） |
| `nginx/` | 一个单独的 nginx 实例：`127.0.0.1:19531`，`/` 是页面，`/api/v1/` 转到 19530。用的是 A 上 `/usr/local/nginx/sbin/nginx` 这个程序，但配置、pid、日志都在这里，**A 上原来运行的 nginx 不受影响** |
| `files/` | 上传、导出、路由文件等的目录 |
| `logs/` | `out.log`（启动输出和日志）、`portal.log`；nginx 的日志在 `nginx/logs/` |
| `start.sh` / `stop.sh` | 启动、停止 Portal 和它的 nginx（按各自的 pid 文件） |

| 依赖 | 用的是 |
| --- | --- |
| 数据库 | A 上 MySQL 8.0.40 的 `portal_test`：仓库 `db/` 下的建表脚本，加上按实体类生成的其余表；测试数据见《Portal测试环境测试用例》第 1 节（客户、通道来自测试网关的 cm.cfg，国家、单价来自路由预览的测试数据，网关监控数据从 `gwm_preview` 复制） |
| Redis | 测试网关 Redis（172.19.4.38:8386）的第 9 个库；网关用第 0 个，互不影响 |

## 3. 不连外部的部分

| 功能 | 设置 | 结果 |
| --- | --- | --- |
| 计费系统、客户和国家信息的同步、单价同步 | `billing.*` 指向 `127.0.0.1:9` | 不同步。定时任务每 8 分钟试一次，日志里有连接失败（`ThirdPartyLoginHelper`），可以忽略 |
| 发短信到网关 | `smsgw.http.url` 指向 `127.0.0.1:9` | 不发 |
| 钉钉、CM Texter、SSIR、邮件 | 都指向 `127.0.0.1:9` | 不发；“忘记密码”的邮件发不出去 |
| 路由页面 | 两套网关：POP1 读测试网关真实的状态（Redis 第 0 个库，只读：导入、对比、通道反查都是真实数据），POP2 是第 9 个库（空）；路由文件都写到 `files/routing-sandbox/POP1`、`POP2`；reload 方式 telnet、地址为空（什么也不做） | 可以编辑、导入、预览、发布，**不会动测试网关**：POP1 的发布 40 秒后是 timeout（没有 Core 加载沙箱里的文件），POP2 是 unknown（没有 Core） |
| 网关指标采集 | 没有配采集程序的密钥 | 不接收上报，网关监控页面没有数据 |
| 回调（DR 推送等） | `callback.allowed-sources=127.0.0.1` | 只接受本机 |

客户、国家、单价不和计费系统同步；测试用的客户、通道是从测试网关的 cm.cfg 导入的一份（一次性）。CDR、报表等页面是空的。网关监控页面用的是复制的快照，不会更新。

## 4. 维护

```bash
# 启动、停止（A 上）
/usr/local/portal-test/start.sh
/usr/local/portal-test/stop.sh
```

**换新代码**：在 A 上用 JDK 8 构建（《Portal支持MySQL8说明》2.1 的方法，构建目录 `/tmp/portal-full`），然后：

```bash
D=/usr/local/portal-test
$D/stop.sh
cp /tmp/portal-full/portal/quicklaunch-web/target/quicklaunch-web.jar $D/
rm -rf $D/app && mkdir $D/app && (cd $D/app && unzip -q $D/quicklaunch-web.jar)
cp /tmp/portal-full/portal/quicklaunch-web/src/main/resources/config/thirdParty.properties.example $D/app/BOOT-INF/classes/config/thirdParty.properties
# 页面：把仓库的 portal/app 拷到 $D/web/；数据库有新的建表脚本时在 portal_test 上执行
$D/start.sh
```

**删掉这套环境**：`stop.sh`，删除 `/usr/local/portal-test`、数据库 `portal_test`、Redis 第 9 个库里它写的键。

## 5. 部署时的检查（2026-12-10）

部署的是 `29f232b` 的代码。

| 检查 | 结果 |
| --- | --- |
| 启动 | 约 15 秒；日志里有 `password hashing on`、`cors.allowed-origins empty`、`callbacks taken from 127.0.0.1`、`admin.login.mfa.enabled=false` 的 WARN |
| 页面（经 nginx） | `index.html`、`desktop.html`、`routing-v2.html`、`monitor-chart-gateway.html`、`xadmin.js` 都是 200；`xadmin.js` 的 `globalHost` 为空（页面和接口同一个地址） |
| 经 nginx 登录 | 直接返回 token（二次验证关闭），没有验证码挑战 |
| 用 token 调接口 | 管理员信息、路由文件列表都正常（超级管理员 `canEdit: true`） |
| 从机器外访问 19531 | 连不上（只在本机监听） |
| 运行后的日志 | 0 个 SQL 错误；除了连不上计费系统（`127.0.0.1:9`），没有其他 ERROR、WARN |

部署中的一个问题：目录权限开始设成了 750，nginx 的工作进程（非 root）读不了页面，返回 403；改成 755 后正常，`secrets.env`、`accounts.txt` 仍然只有 root 能读。

## 6. 测试用例

见《Portal测试环境测试用例》（2026-12-10：61 个用例，测试数据和结果）。工具和配置的源码在仓库的 `portal/tools/testenv/`（`application-test.properties`、`nginx.conf`、`start.sh`、`stop.sh`、`Seed.java`、`Cases.java`、`Cases2.java`；不含密钥，密码都是环境变量）；A 上在 `/usr/local/portal-test/tools/`：`Seed.java`（准备测试数据，执行过一次）、`Cases.java`、`Cases2.java`（用例，可以重复执行：`set -a; . secrets.env; set +a; java -cp "app/BOOT-INF/lib/*" tools/Cases.java`，JDK 17 的 `/usr/bin/java`）。

`config/application-test.properties.1` 是改成两套网关之前的配置。

## 7. 更新记录

| 时间 | 代码 | 内容 |
| --- | --- | --- |
| 2026-12-11 12:07 | `398e01d` | DR 结果监控（网关《DR结果监控设计》）：“网关性能监控”业务流量区两张图，“客户/通道监控”两个视角的 DR 结果图和表格。按第 4 节换 jar 和页面，备份在 `backup-20261211/`。登录后调新接口 `chart/gwSsid/drTable`（客户、通道）、两张系统图、两张按 ssid 的图都正常；测试环境的监控数据是之前复制的快照，没有 DR 结果的数，表格为空 |

