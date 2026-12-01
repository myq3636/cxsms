# 共享 conf 下按机器启动模块设计

> 日期：2026-12-01。状态：**已实现并在测试环境部署**，第 8 节按建议确认（2026-12-01）。实现和实测见第 9 节。
>
> 背景：两台机器（A 172.19.4.38、B 172.19.4.39）通过 NFS 共用同一个 `conf/`，`conf/a2p_modules.conf` 列出整个集群的模块。启动脚本如果直接按这个文件启动，每台机器都会把所有模块启一遍。

## 1. 现状

### 1.1 a2p_modules.conf

```text
# enabled|module|role|class|nodeId|jvmProfile|order|startCmd|stopCmd
1|CoreEngine1|core|com.king.gmms.routing.DeliveryRouter|0|core|10||
1|CoreEngine2|core|com.king.gmms.routing.DeliveryRouter|0|core|10||
...
```

两个用途：

| 谁读 | 用来做什么 | 要不要看到全部模块 |
|---|---|---|
| Java（`ModuleManager`，所有模块启动时） | 集群里有哪些模块：Client 个数（通道连接数按 Client 平分）、Server、Core 列表等 | **要**，必须是整个集群 |
| 启动 / 停止脚本（`bin/a2pStart.sh`、`a2pShut.sh`） | 这台机器要启动 / 停止哪些模块 | **只要本机的** |

Java 只要求至少 4 列（`parts.length >= 4`），后面多几列不影响。

### 1.2 现在的做法（2026-12-01 两台机器部署时）

每台机器 `bin/` 下放一个 `a2p_modules.host.conf`（`bin` 不共享），只列本机的模块；`a2pStart.sh`、`a2pShut.sh` 优先读它，没有时读 `conf/a2p_modules.conf`。

问题：
- 模块的行在共享文件和两份 host 文件里各写一遍，增减模块（扩容手册）要改三处，容易漏、容易不一致（例如共享文件里改了 JVM 档位，host 文件没改，启动用的是旧的）。
- 从共享文件看不出哪个模块在哪台机器。
- 没有任何保护：host 文件写错、或者有人在 A 上手工 `a2pStart.sh CoreEngine2`，同一个模块就会在两台机器上各跑一个（同一个消费者名、同一组分片，消息会被重复或交错处理）。

## 2. 方案：在共享文件里加 host 列

`conf/a2p_modules.conf` 在最后加第 10 列 `host`：

```text
# enabled|module|role|class|nodeId|jvmProfile|order|startCmd|stopCmd|host
1|CoreEngine1|core|com.king.gmms.routing.DeliveryRouter|0|core|10|||172.19.4.38
1|CoreEngine2|core|com.king.gmms.routing.DeliveryRouter|0|core|10|||172.19.4.39
1|CoreEngine3|core|com.king.gmms.routing.DeliveryRouter|0|core|10|||172.19.4.39
1|MultiSmppClient1|smpp-client|com.king.gmms.client.MultiSmppClient|0|client|20|||172.19.4.38
1|MultiSmppClient2|smpp-client|com.king.gmms.client.MultiSmppClient|0|client|20|||172.19.4.39
1|MsgQueueMonitor1|mqm|com.king.gmms.mqm.MsgQueueMonitor|0|mqm|30|||172.19.4.38
1|MsgQueueMonitor2|mqm|com.king.gmms.mqm.MsgQueueMonitor|0|mqm|30|||172.19.4.39
1|MultiSmppServer1|smpp-server|com.king.gmms.listener.smppserver.MultiSmppServer|0|server|40|||172.19.4.38
1|MultiSmppServer2|smpp-server|com.king.gmms.listener.smppserver.MultiSmppServer|0|server|40|||172.19.4.39
```

| 规定 | 说明 |
|---|---|
| 写什么 | 这台机器的**内网 IP**（网卡上能看到的地址，如 172.19.4.38）。公网 IP（8.219.93.186）是云的 NAT 地址，机器上看不到，**不能用**。也可以写主机名或别名（2.2） |
| 一行一个 | 一个模块只属于一台机器；写多个（`a,b`）时启动脚本报错、不启动这个模块 |
| 匹配 | 脚本取本机的身份：所有网卡的 IPv4（`hostname -I`）、`hostname`、`hostname -s`、`bin/a2p_host.env` 里的 `A2P_HOST_ALIAS`（可选）；`host` 列等于其中之一就是本机的 |
| Java | 不改：仍读全部行，`host` 列忽略 |

### 2.1 单机和多机的兼容

| 文件里的 host 列 | 叫法 | 启动脚本的做法 |
|---|---|---|
| 所有行都没写（现在的单机文件） | 单机模式 | 和现在一样：启动所有 `enabled=1` 的模块 |
| 至少有一行写了 | 多机模式 | 只启动 `host` 等于本机的；**没写 host 的行哪台都不启动**，打印 `CommonHttpServer1 has no host in a2p_modules.conf (multi-host): not started` |

多机模式下不写 host 的行不启动，是为了防止“忘了写”导致两台都起同一个模块。

### 2.2 IP 会变的情况：用别名

机器换 IP（重建、迁移）时，要改共享文件里这台机器的所有行。不想依赖 IP 的话，`host` 列写别名，比如 `gw-a`、`gw-b`，每台机器 `bin/a2p_host.env`（不共享）写一行：

```text
A2P_HOST_ALIAS=gw-a
```

IP 和别名可以混用，脚本都认。建议：**两台机器长期固定内网 IP 的直接写 IP**（用户问到的做法，看文件就知道在哪），以后要做机器替换时再改用别名。

## 3. 启动 / 停止脚本

| 命令 | 现在 | 改后 |
|---|---|---|
| `a2pStart.sh` | 读 host 文件（有时），启动全部 | 读 `conf/a2p_modules.conf`，启动本机的 |
| `a2pStart.sh core` | 按角色选 | 本机的里面按角色选 |
| `a2pStart.sh CoreEngine2`（CoreEngine2 是 B 的，在 A 上执行） | 会启动 | **拒绝**：`CoreEngine2 runs on 172.19.4.39, not on this machine (172.19.4.38)`，退出码 1 |
| `a2pStart.sh --any-host CoreEngine2` | — | 照样启动（临时把模块挪到这台机器时用，见第 5 节），打印 WARN。（`--force` 原来就有别的意思：模块在跑时先 kill 再启动，所以用 `--any-host`） |
| `a2pStart.sh --dry-run` | 列出要启动的 | 列出本机的，另外列出“别的机器的”和“没写 host 不启动的” |
| `a2pShut.sh` | 同启动的选法 | 同上：只停本机的 |
| `a2pStop.sh`（日常用的停止） | 不读模块清单：用 `ps` 找本机所有 `GmmsLauncher` 进程，`kill`，5 秒后还在的 `kill -9`；可以带模块名 | 不变，本来就只停本机进程（开头调用的 `StartupModuleManager` 类在现在的 jar 里没有，那一行报错不影响后面） |
| `a2pKill.sh` | 2017 年的旧脚本（jdk1.6、`com.aicent` 包），不能用 | 不用 |
| `--config FILE`、`A2P_MODULE_CONF` | 指定文件 | 不变 |

`bin/a2p_modules.host.conf` 不再用：迁移后改名 `.bak`；如果还在，脚本打印 WARN `bin/a2p_modules.host.conf is not used any more, the host column of conf/a2p_modules.conf decides` 并忽略它（避免两种做法混用）。

解析：脚本现在用 `IFS='|' read -r enabled module role class_name node_id profile order start_cmd stop_cmd`，改成多读一个 `host`；没有第 10 列时 `host` 为空（单机文件不受影响）。

## 4. 防止同一个模块在两台机器上跑（运行时保护）

第 2、3 节解决了“正常启动不会重复”，但挡不住有人在另一台机器用 `--any-host`、或用旧脚本、手工 `java …` 启动。加一个运行时保护：

- 模块启动时（`GmmsLauncher` 初始化 Redis 之后）在 state Redis 上 `SET system:module:owner:{模块名} {本机IP}:{pid} NX EX 60`，之后每 20 秒续期；
- 设置失败、而且值是**另一台机器**（或同机另一个 pid）且还在续期：日志 ERROR `CoreEngine2 is already running on 172.19.4.39 (pid 12345), this one exits`，进程退出；
- 正常停止时删除；进程被 kill 时 60 秒后自动过期，可以在别的机器启动。

这一节和脚本无关，是 Java 的改动（一个小类 + 启动时调用），作为可选项（第 8 节问题 3）。

## 5. 运维操作

| 场景 | 操作 |
|---|---|
| 新增模块（扩容） | 共享文件加一行，`host` 写目标机器；在目标机器 `a2pStart.sh 模块名`。只改一处 |
| 把模块从 A 挪到 B | 在 A `a2pShut.sh 模块名` → 改这一行的 `host` 为 B → 在 B `a2pStart.sh 模块名` |
| A 宕机，临时在 B 拉起 A 的模块 | 在 B `a2pStart.sh --any-host 模块名`（运行时保护：A 的进程已不存在、标记过期后才能起来，最多 `ModuleOwnerTTLSeconds`）；恢复后改 `host` 或挪回去 |
| 看模块分布 | `grep -v '^#' conf/a2p_modules.conf \| awk -F'\|' '$1==1{print $10, $2}' \| sort` |
| 单机部署 | 不写 host 列，和现在一样 |

## 6. 迁移步骤（测试环境）

1. 两台机器备份 `bin/a2pStart.sh`、`bin/a2pShut.sh`、`conf/a2p_modules.conf`。
2. 换上新脚本（两台都要，`bin` 不共享）。
3. 共享的 `conf/a2p_modules.conf` 每行加 host（按现在两份 host 文件的分配）。
4. 两台各跑 `a2pStart.sh --dry-run`，核对只列出本机的模块、和 host 文件一致。
5. `bin/a2p_modules.host.conf` 改名 `.bak`。
6. 不需要重启模块（Java 不读 host 列）；下次启停按新方式。
7. 更新《扩容操作手册》《性能测试部署与执行手册》第 10 节里关于 host 文件的说明。

## 7. 测试用例

在测试服务器上用 `--dry-run` 和实际启停验证：

| # | 情况 | 预期 |
|---|---|---|
| MH-01 | A `--dry-run` | 只列 A 的 4 个模块；另列 B 的 5 个 |
| MH-02 | B `--dry-run` | 只列 B 的 5 个 |
| MH-03 | A `a2pStart.sh core` | 只启动 CoreEngine1 |
| MH-04 | A `a2pStart.sh CoreEngine2` | 拒绝，退出码 1，不启动 |
| MH-05 | A `a2pStart.sh --any-host CoreEngine2`（B 上 CoreEngine2 停着） | 启动，WARN |
| MH-06 | 有一行没写 host（多机模式） | 两台都不启动它，打印说明 |
| MH-07 | 所有行都没写 host（单机文件） | 启动全部（和现在一样） |
| MH-08 | host 写主机名 / `hostname -s` / 别名（`a2p_host.env`） | 都能匹配 |
| MH-09 | host 写公网 IP | 哪台都不匹配，dry-run 列为“不在本机” |
| MH-10 | host 写两个值 | 报错，不启动这个模块 |
| MH-11 | `a2pShut.sh` | 只停本机的 |
| MH-12 | `bin/a2p_modules.host.conf` 还在 | WARN，忽略 |
| MH-13 | B 上 CoreEngine2 在跑，A 上 `--any-host` 启动 CoreEngine2 | A 的进程 ERROR 退出，B 不受影响 |
| MH-14 | B 上 kill -9 CoreEngine3，立刻在 B 重新启动 | 立即接管（本机已不在的进程）；在 A 启动则等标记过期（`ModuleOwnerIT` MO-05） |
| MH-15 | 全量启停：两台 `a2pStop.sh` 后 `a2pStart.sh` | 9 个模块各在自己的机器上，没有重复 |

## 8. 待确认

| # | 问题 | 建议 |
|---|---|---|
| 1 | host 列写内网 IP（如你所说），还是别名 | 内网 IP，同时支持别名（`a2p_host.env`），IP 会变时再用别名 |
| 2 | 多机模式下没写 host 的行：两台都不启动（建议），还是两台都启动 | 都不启动：忘写 host 不至于起两份 |
| 3 | 要不要做第 4 节的运行时保护（Redis owner key，同一模块只能有一个进程） | 做：脚本挡不住手工和 `--any-host` 的误操作，重复运行的后果严重；改动小 |
| 4 | 启动脚本现在只在服务器上（不在 git 里）。要不要把 `a2pStart.sh`、`a2pShut.sh` 放进仓库（例如 `tools/a2p-bin/`），部署时从仓库拷 | 放进仓库：两台机器的脚本要保持一致，改动有记录、可回归 |

## 9. 实现和实测（2026-12-01）

### 9.1 改动

| 部分 | 内容 |
|---|---|
| 脚本（仓库 `tools/a2p-bin/`） | `a2p_hosts.sh`（新，判断一行是不是本机的）；`a2pStart.sh`、`a2pShut.sh`：读共享清单、按 host 过滤、`--any-host`、读行时多读第 10 列（否则 host 会被并进 `stopCmd`，`a2pShut.sh` 会把它当自定义停止命令）；`a2pStart.sh --dry-run` 不再去启动 smsui（原来 dry-run 也会执行 `startUI.sh`）；`a2pStop.sh` 原样放进仓库 |
| Java | `com.king.gmms.ha.ModuleOwner`（新）；Core、Client、Server、HTTP Server、MQM 在 `initRedisClient` 之后、取分片 / 监听之前调用 `ModuleOwner.claim`；`ModuleStatusReporter.start` 里也调用一次（重复调用不影响）。被拒时用 `Runtime.halt` 退出，不跑关闭钩子（钩子会删掉同名模块的状态 key，影响正在运行的那个）。本机已不在的进程（pid 不存在）留下的标记直接接管，`kill -9` 后马上重启不用等过期 |
| 配置 | GmmsConfig `ModuleOwnerCheckEnable`（默认 true）、`ModuleOwnerTTLSeconds`（默认 60），重启生效 |
| 测试 | `ModuleOwnerIT`（`regression/suites.txt`）11 项：抢到、同进程重复、续期、本机第二个进程退出、别的机器占着退出、本机已死进程接管、关闭检查、空闲时被抢到、`ModuleStatusReporter.start` 也抢、正常停止释放、释放不删别人的 |

### 9.2 测试环境部署（2026-12-01 20:20）

1. 备份：两台 `bin/a2pStart.sh`、`a2pShut.sh`、`a2pStop.sh`（`.bak.20261201h`），共享 `conf/a2p_modules.conf`（`.bak.20261201h`），jar（`a2p.jar.20261201e`）。
2. 两台换上新脚本；共享清单 9 个启用的行加 host（A 172.19.4.38：CoreEngine1、MultiSmppClient1、MsgQueueMonitor1、MultiSmppServer1；B 172.19.4.39：CoreEngine2、CoreEngine3、MultiSmppClient2、MsgQueueMonitor2、MultiSmppServer2）；两台 `bin/a2p_modules.host.conf` 改名 `.bak.20261201h`。
3. 两台 `a2pStop.sh`，换 jar，A、B 各自 `a2pStart.sh`。

| # | 结果 |
|---|---|
| MH-01 / 02 | A `--dry-run`：本机 4 个，另列 B 的 5 个；B：本机 5 个，另列 A 的 4 个 ✓ |
| MH-04 | A `--dry-run CoreEngine2`：`CoreEngine2 runs on 172.19.4.39, not on this machine ...`，退出码 1 ✓ |
| MH-06 / 07 / 08 / 10 / 12 | 在开发机上用临时目录和别名验证（没写 host 的行两边都不起；单机文件起全部；别名匹配；写两个 host 报错；旧 host 文件 WARN 忽略）✓ |
| MH-15 | 两台停、起：A 4 个、B 5 个；`system:module:owner:*` 9 个，各是本机的 `主机名/内网IP:pid`；3 个 Core 路由、号码路由 ok ✓ |
| MH-13 | A 上 `--any-host CoreEngine2`：新进程 `[MODULE-OWNER] CoreEngine2: it is already running in izt4najz7n06u4csu5lewbz/172.19.4.39:190672 ...` 退出；B 的 CoreEngine2 和标记都没变 ✓ |
| MH-14 | B 上 `kill -9` CoreEngine3 后立刻 `a2pStart.sh CoreEngine3`：`the claim of ...:190688 (a process of this machine that is gone) taken over`，新进程运行 ✓ |

回退：两台恢复 `.bak.20261201h` 的脚本和 `bin/a2p_modules.host.conf`，共享清单恢复 `.bak.20261201h`（或保留 host 列：旧脚本会把它读进 `stopCmd`，所以要和旧脚本一起回退），jar 换回 `a2p.jar.20261201e`；或只关 `ModuleOwnerCheckEnable=false`。
