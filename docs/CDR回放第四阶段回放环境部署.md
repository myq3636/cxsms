# CDR 回放第四阶段：回放环境的搭建和运行步骤

> 日期：2026-12-11。《CDR回放对比测试设计》第 7 节的第 4 阶段。本文是**操作手册**：搭一套专门的回放环境，把第 2 阶段在线上做好的回放数据、配置快照放上去，旧版本、新版本的网关各跑一次回放，收集结果给第 5 阶段对比。**本阶段没有实际搭建**，按本文自行操作。
> 用到的工具都在 `tools/cdr-replay`（`build.sh` 编译成 `cdr-replay.jar`），各工具的说明见第 1～3 阶段的文档。系统准备、JDK、MySQL、Redis 的安装和 a2p 的目录结构引用《两台机器全新部署手册》（下称“部署手册”），本文只写回放环境不同的地方。

## 0. 总览

```text
 线上（CDR、配置所在的机器）                         回放机（单独一台，不能出网）
 ┌───────────────────────────────┐                   ┌────────────────────────────────────────────────┐
 │ CdrProfile  看数据是否完整     │                   │ Redis ×3（state/submit/report）  MySQL gmms_replay│
 │ CdrExtract  取数据、脱敏(钥匙) │── replay.jsonl.gz ─►│ a2p：CoreEngine1 MultiSmppClient1               │
 │ ConfigSnapshot 配置快照、检查   │── snap/ ──────────►│      MsgQueueMonitor1 MultiSmppServer1(26272)   │
 └───────────────────────────────┘                   │ ReplayRun：客户 → 26272；通道 ← 27001            │
                                                     └────────────────────────────────────────────────┘
 每次回放：清空 → 换 jar（旧 / 新）→ 启动 → ReplayRun → 收集 run/、cdr/、log/ → 停止
```

| 步骤 | 在哪 | 章节 | 大约时间 |
| --- | --- | --- | --- |
| 1. 准备回放机：系统、JDK、Redis、MySQL、a2p 目录 | 回放机 | 2、3 | 半天（第一次） |
| 2. 准备回放环境自己的配置（`env-conf/`、`target.properties`） | 回放机，拷到线上 | 4 | 1 小时 |
| 3. 编译工具和两个版本的 a2p.jar | 开发机 | 5 | 半小时 |
| 4. 在线上取回放数据、做配置快照 | 线上 | 6 | 1 小时 |
| 5. 装上配置快照 | 回放机 | 7 | 半小时 |
| 6. 回放：旧对旧两次、新一次 | 回放机 | 8、9 | 每次 = 时间段长度 + 收尾 |

## 1. 环境规划

### 1.1 用一台单独的机器（建议）

| 项 | 建议 |
| --- | --- |
| 机器 | 单独一台，**不和线上、测试机 A/B 共用**。规格：8 核、16 GB 内存以上（回放一小时的线上流量，按第 1 阶段画像里的每分钟条数估算；不够时用 `--per-stratum` 抽样），系统盘之外 100 GB 数据盘（CDR、日志） |
| 系统 | 和线上相同的 OS、JDK 17（部署手册第 2～4 节，系统参数照做） |
| 网络 | **不能出网**：云安全组只放通进来的 ssh，出方向全部拒绝（或只允许本机、内网的软件源）。配置快照的地址检查是第一道保险，这里是第二道：即使配置里漏了一个地址，也连不出去 |
| 时钟 | NTP 同步。按时间段路由的客户：回放时的时钟不是线上的时间，见 9.3 |

### 1.2 回放机上的服务和端口

| 服务 | 端口 | 说明 |
| --- | --- | --- |
| Redis state | 18386 | 1 个主库，没有从库 |
| Redis submit | 18387 | 1 个主库（线上几个主库都可以合成一个：分片按 `TotalShards` 走，和主库个数无关） |
| Redis report | 18388 | 1 个主库 |
| MySQL 8.0 | 3306 | 库 `gmms_replay`，账号 `replay` |
| MultiSmppServer1 | 26272 | 客户模拟器连这里 |
| 通道模拟器（ReplayRun） | 27001 | 快照里所有 SMPP 通道连这里（`ConfigSnapshot --smpp-port`） |
| HTTP 模拟器 | 27080 | 快照里 HTTP 通道、`mnpqueryurl` 指到这里；**第 3 阶段还没有实现 HTTP 应答**，端口上没有服务（见 9.3） |

全部只在本机通信（`127.0.0.1`）。

### 1.3 只能和测试机共用时（不建议）

必须全部满足，否则会和机器上的网关互相影响：

- a2p 放在另一个目录（如 `/usr/local/a2p-replay`），所有脚本前加 `A2P_HOME=/usr/local/a2p-replay`。`a2pStart.sh`、`a2pShut.sh` 按 `A2P_HOME`（进程的 `-Da2p_home`）区分，不会碰另一套；**不要用 `a2pStop.sh`**：它写死了 `/usr/local/a2p`，还会去停 smsui，会把机器上原来的网关停掉；
- Redis、MySQL **用单独的实例和库**，端口不能和那套网关一样；
- Server 端口、模拟器端口不能和机器上已有的冲突（`ss -ltn` 先看）；
- 回放会占 CPU、内存，压测和回放不要同时做。

## 2. 准备回放机

### 2.1 系统、JDK、MySQL

按部署手册第 2、3、4、5 节做（只装一台，不做主从、NFS）。MySQL：

```bash
mysql -uroot -p <<'SQL'
CREATE DATABASE gmms_replay DEFAULT CHARACTER SET utf8mb4;
CREATE USER 'replay'@'127.0.0.1' IDENTIFIED BY '<回放库密码>';
GRANT ALL ON gmms_replay.* TO 'replay'@'127.0.0.1';
SQL
mysql -ureplay -p -h127.0.0.1 gmms_replay < docs/sql/gmms_schema_base.sql     # 仓库里的建表脚本（已含 DR 错误码、路由级别、InSenderAddr）
mysql -ureplay -p -h127.0.0.1 -N -e "SHOW TABLES FROM gmms_replay"              # cdr csmq iqdq pmq qdq rdq rmq sdq smq wdq
```

**线上的数据库版本比仓库的建表脚本新时**（线上加过列），以线上的表结构为准：在线上 `mysqldump --no-data gmms` 导出表结构用来建表（只导结构，不导数据）。

### 2.2 Redis 7.4.9，三个实例

编译安装同部署手册 6.1。配置用部署手册 6.2 的模板，**以下几处不同**：

```conf
port {18386|18387|18388}
bind 127.0.0.1
requirepass <回放 Redis 密码>
# 回放环境每次都清空：不持久化，允许 FLUSHALL（线上模板禁用了它）
appendonly no
save ""
# 不要这两行：rename-command FLUSHDB "" / rename-command FLUSHALL ""
maxmemory 4gb
maxmemory-policy noeviction
# 没有 replicaof
```

```bash
for p in 18386 18387 18388; do mkdir -p /mnt/redisdata/$p; /usr/local/redis-7.4.9/src/redis-server /usr/local/redis-7.4.9/conf/redis$p.conf; done
export REDISCLI_AUTH='<回放 Redis 密码>'
for p in 18386 18387 18388; do /usr/local/redis-7.4.9/src/redis-cli -h 127.0.0.1 -p $p ping; done     # PONG ×3
```

## 3. a2p 目录

```bash
R=/usr/local/a2p        # 单独的回放机用默认目录；共用机器时改成 /usr/local/a2p-replay，下文的命令都加 A2P_HOME=$R
mkdir -p $R/{bin,log,run,cdr,queue/exceptionMsg,queue/sdq,temp,tempfile,tempFile,msgbackup,backup,Gmms/WEB-INF/lib,conf,jars,runs}
cp tools/a2p-bin/{a2pStart.sh,a2pShut.sh,a2p_hosts.sh,a2pctl.sh} $R/bin/ && chmod +x $R/bin/a2p*.sh
# 停止一律用 a2pShut.sh（按 A2P_HOME 找本机的模块）；a2pStop.sh 写死了 /usr/local/a2p，回放环境不用它
```

| 目录 | 内容 |
| --- | --- |
| `Gmms/WEB-INF/lib/` | 依赖的 jar：从现有环境整套复制（部署手册 8.2；依赖 jar 不在仓库里）。`a2p.jar` 每次回放前从 `jars/` 换上（第 8 节） |
| `jars/` | 两个版本的 `a2p.jar`：`a2p-old.jar`（线上正在运行的版本）、`a2p-new.jar`（要上线的版本），第 5 节 |
| `conf/`、`Gmms/GmmsConfig.properties` | 配置快照装上来（第 7 节） |
| `runs/` | 每次回放的结果（第 8 节） |
| `replay/` | `cdr-replay.jar`、`replay.jsonl.gz`、快照的 `replay-accounts.json` |

## 4. 回放环境自己的配置

这些是回放机的，不是线上的。**先在回放机上准备好，拷到线上做快照时用**（第 6.3 节）。

### 4.1 `env-conf/`（`ConfigSnapshot --env-conf`）

```text
env-conf/
  a2p_modules.conf      回放机的模块（下面）
  log4j2.xml            用现有测试环境的（确认日志写到 $R/log）
```

`a2p_modules.conf`（第 10 列写回放机自己的 IP，`hostname -I` 的第一个；单机所以 nodeId 都是 1）：

```text
# enabled|module|role|class|nodeId|jvmProfile|order|startCmd|stopCmd|host
1|CoreEngine1|core|com.king.gmms.routing.DeliveryRouter|1|core|10|||{回放机IP}
1|MultiSmppClient1|smpp-client|com.king.gmms.client.MultiSmppClient|1|client|20|||{回放机IP}
1|MsgQueueMonitor1|mqm|com.king.gmms.mqm.MsgQueueMonitor|1|mqm|30|||{回放机IP}
1|MultiSmppServer1|smpp-server|com.king.gmms.listener.smppserver.MultiSmppServer|1|server|40|||{回放机IP}
```

- `ModuleManagement.xml` 网关已经不读（`ModuleManager` 的注释），不用给；`gmmsconfig/`、`ssl/`：不用 HTTPS 客户、不用 `a2pGmmsConfig.sh` 时不用给。
- 线上有多个 Core、Client 时，回放环境一个也可以：每个模块只读自己名字的分片配置（`CoreShard.{模块名}`，`GmmsUtility.initCoreShardAssignment`），一个 Core 拿全部分片即可。要看多 Core 下的行为时，按线上的个数写，同时改 4.2 的分片。

### 4.2 `target.properties`（`ConfigSnapshot --target`）

从 `tools/cdr-replay/target.properties.example` 复制，改成下面这样。**线上 GmmsConfig 里所有带地址的项都要在这里**（否则快照的检查不通过），再加上单机的模块、分片：

```properties
# 本机
ServerIP={回放机IP}
ServiceIP=127.0.0.1
ScreenedIPs=
DNSAddress=127.0.0.1
NMGAddress=127.0.0.1
NodeID=1

# Redis（2.2）
Redis_isAuth=true
Redis_password=<回放 Redis 密码>
Redis_master_host=127.0.0.1
Redis_master_port=18386
Redis_slave_host=127.0.0.1
Redis_slave_port=18386
Redis_submit_master_host=127.0.0.1
Redis_submit_master_port=18387
Redis_submit_slave_host=127.0.0.1
Redis_submit_slave_port=18387
Redis_report_master_host=127.0.0.1
Redis_report_master_port=18388
Redis_report_slave_host=127.0.0.1
Redis_report_slave_port=18388
Redis_submit_masters=127.0.0.1:18387
Redis_submit_slaves=
Redis_report_masters=127.0.0.1:18388
Redis_report_slaves=

# MySQL（2.1）
DS_gmms_URL=jdbc:mysql://127.0.0.1:3306/gmms_replay?autoReconnect=true&useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai
DS_gmms_Login=replay
DS_gmms_Password=<回放库密码>
DS_backupgmms_URL=jdbc:mysql://127.0.0.1:3306/gmms_replay?autoReconnect=true&useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai
DS_backupgmms_Login=replay
DS_backupgmms_Password=<回放库密码>
DS_ccb_URL=jdbc:mysql://127.0.0.1:9/none

# 单机的模块和分片：TotalShards 用线上的值（线上 GmmsConfig 里 grep ^TotalShards），N = TotalShards - 1
CoreShard.CoreEngine1=0-N
ClientShard.MultiSmppClient1=0-N
MultiSmppServer1.Port=26272
```

- `TotalShards`、`StreamShardsDefault` **不要改**，用线上的值（快照会保留）。
- `MultiSmppServer1.*` 的其他项（`Asynchronous`、`SenderNumber` 等）：线上有 `MultiSmppServer1` 这个名字时快照会保留；线上的 Server 叫别的名字（如 `MultiSmppServer3`）时，把那一组项照抄成 `MultiSmppServer1.*` 加到这里。`MultiSmppClient1.*` 同理。
- 这个文件里有回放 Redis、MySQL 的密码，权限 600。

## 5. 编译（开发机）

```bash
# 工具
cd tools/cdr-replay && ./build.sh && for c in CdrProfile CdrExtract ConfigSnapshot ReplayRun; do java -cp cdr-replay.jar replay.$c --selftest | tail -1; done

# 两个版本的 a2p.jar：分别 checkout 两个版本编译（部署手册 8.2 的做法）
git worktree add /tmp/a2p-old <线上的提交>        # 线上正在运行的版本
git worktree add /tmp/a2p-new <要上线的提交>
for v in old new; do (cd /tmp/a2p-$v && rm -rf /tmp/out-$v && mkdir /tmp/out-$v && find src -name '*.java' > /tmp/srcs-$v.txt \
  && javac --release 17 -nowarn -encoding UTF-8 -cp "jar/*" -d /tmp/out-$v @/tmp/srcs-$v.txt && jar cf /tmp/a2p-$v.jar -C /tmp/out-$v .); done
md5sum /tmp/a2p-old.jar /tmp/a2p-new.jar          # 记下来，和线上的 a2p.jar 核对 old 的 md5
```

编译命令和 `regression/run.sh` 里的相同（JDK 17，依赖在仓库的 `jar/`）。

拷到回放机：`cdr-replay.jar` → `$R/replay/`，`a2p-old.jar`、`a2p-new.jar` → `$R/jars/`。

## 6. 在线上取数据、做快照

在能读到 CDR 和配置的线上机器上，单独建一个只有自己能读的目录：

```bash
umask 077; mkdir -p ~/replay && cd ~/replay      # 放 cdr-replay.jar、target.properties、env-conf/
```

### 6.1 选时间段，看数据是否完整（第 1 阶段）

- 选一个流量有代表性的小时（第一次建议 1 小时；按第 1 阶段画像的“每分钟消息数”估算回放机的负载）。
- **把一个集群所有 Core 的 CDR 放在一起**（各台的 `cdr/link/`，比时间段前后各多 1 小时的文件；可以 gzip 后拷到一台）。

```bash
java -Xmx8g -cp cdr-replay.jar:/usr/local/a2p/Gmms/WEB-INF/lib/libphonenumber-8.13.10.jar replay.CdrProfile \
    --cm /usr/local/a2p/conf/cm.cfg --from "2026-12-15 10:00" --to "2026-12-15 11:00" --out profile.md cdr-all/
```

看 `profile.md` 第 2 节：“只有后半段”只能是很少的一点（时间段边上）。比例高说明少了某台 Core 的 CDR，补齐再做。

### 6.2 回放数据（第 2 阶段）

```bash
java -cp cdr-replay.jar replay.CdrExtract --new-key key.hex          # 只做一次；钥匙留在线上，不拷走
java -Xmx8g -cp cdr-replay.jar replay.CdrExtract --key key.hex \
    --from "2026-12-15 10:00" --to "2026-12-15 11:00" --content mask \
    --out replay.jsonl.gz cdr-all/
zcat replay.jsonl.gz | head -1        # header：messages、mt、mo
```

- 第一次可以加 `--per-stratum 20`（每个“客户 × 通道 × 经历”最多 20 条），条数少、覆盖面全，先把流程跑通。
- `--content keep`（内容不脱敏）只在回放机的数据管理允许时用（设计待确认 1）。

### 6.3 配置快照（第 2 阶段）

```bash
java -cp cdr-replay.jar replay.ConfigSnapshot --conf /usr/local/a2p/conf --gmms /usr/local/a2p/Gmms/GmmsConfig.properties \
    --out snap --sim-host 127.0.0.1 --smpp-port 27001 --http-port 27080 \
    --password '<回放密码>' --target target.properties --env-conf env-conf
echo $?                               # 必须是 0
sed -n '/^## 1/,/^## 3/p' snap/snapshot-report.md
```

- 退出码 1：报告第 2 节列出了还没处理的地址（文件、行号、配置项）。线上 GmmsConfig 的项：加到 `target.properties`；cm.cfg、其他文件里的：确认是什么，改 target 或者向开发确认工具是否要处理；**不要为了通过而 `--allow` 外部地址**。
- `--password` 是回放环境里所有客户、通道的密码（客户模拟器用它 bind；通道模拟器不检查），和线上的密码无关。

### 6.4 拷到回放机

```bash
tar czf replay-$(date +%Y%m%d).tgz replay.jsonl.gz snap profile.md    # 不含 key.hex
# 拷到回放机 $R/replay/ 后，线上的 snap/、replay.jsonl.gz 可以删掉（钥匙保留，下次取数据还用）
```

回放数据（号码、内容已脱敏）和配置快照（密码已换，但有客户、通道的名称和 system_id）按线上数据的要求传输、保管，用完删除。

## 7. 装上配置快照（回放机）

```bash
cd $R/replay && tar xzf replay-*.tgz
cp -r snap/conf/. $R/conf/
cp snap/Gmms/GmmsConfig.properties $R/Gmms/GmmsConfig.properties
chmod -R go-rwx $R/conf $R/Gmms/GmmsConfig.properties

# 核对
$R/bin/a2pStart.sh --dry-run                                        # 列出本机 4 个模块
G=$R/Gmms/GmmsConfig.properties
grep -nE '^(ServerIP|Redis_.*(host|port|masters)|DS_gmms_URL|TotalShards|CoreShard|ClientShard|MultiSmppServer1\.Port)' $G
grep -c $'\r$' $G                                                   # 0
grep -h '^OutgoingConnection' $R/conf/cm.cfg | grep -c 'URL=' ; grep -h '^OutgoingConnection' $R/conf/cm.cfg | grep 'URL=' | grep -vc 'URL=127.0.0.1'   # 第二个是 0：每个通道都指到模拟器
```

配置快照的地址检查在线上已经做过；回放机不能出网是第二道保险（1.1）。

## 8. 一次回放

每次回放都**从干净的状态**开始、用**同一份**回放数据和配置快照，只换 jar。下面的步骤可以存成回放机上的脚本 `$R/replay/replay-once.sh 标签 版本`（如 `replay-once.sh A1 old`）：

```bash
#!/bin/bash
# replay-once.sh LABEL old|new: one replay from a clean state (docs/CDR回放第四阶段回放环境部署.md 8)
set -eu
LABEL=$1; VER=$2
R=${A2P_HOME:-/usr/local/a2p}; export A2P_HOME=$R
OUT=$R/runs/$LABEL; [ -e "$OUT" ] && { echo "$OUT exists"; exit 1; }
RC=/usr/local/redis-7.4.9/src/redis-cli
G=$R/Gmms/GmmsConfig.properties
gp() { grep -E "^$1=" "$G" | tail -1 | cut -d= -f2- | tr -d '\r'; }
export REDISCLI_AUTH=$(gp Redis_password)

# 1. stop, clean: Redis, MySQL, files
$R/bin/a2pShut.sh || true; sleep 5
for p in 18386 18387 18388; do $RC -h 127.0.0.1 -p $p --no-auth-warning flushall; done
DB=gmms_replay
for t in $(MYSQL_PWD="$(gp DS_gmms_Password)" mysql -h127.0.0.1 -ureplay -N -e "SHOW TABLES FROM $DB"); do
  MYSQL_PWD="$(gp DS_gmms_Password)" mysql -h127.0.0.1 -ureplay $DB -e "TRUNCATE TABLE \`$t\`"; done
rm -rf $R/cdr/* $R/log/* $R/queue/sdq/* $R/queue/exceptionMsg/* $R/bin/*.out

# 2. the version
cp $R/jars/a2p-$VER.jar $R/Gmms/WEB-INF/lib/a2p.jar
mkdir -p $OUT
{ echo "label=$LABEL version=$VER"; md5sum $R/Gmms/WEB-INF/lib/a2p.jar $G $R/conf/cm.cfg $R/replay/replay.jsonl.gz; date; } > $OUT/env.txt

# 3. start, wait for the Server port
A2P_START_UI=false $R/bin/a2pStart.sh
for i in $(seq 1 60); do ss -ltn | grep -q ':26272 ' && break; sleep 2; done
ss -ltn | grep -q ':26272 ' || { echo "Server did not start"; exit 2; }

# 4. replay (the Client binds to 27001 once ReplayRun listens: it reconnects every few seconds)
java -Xmx4g -cp $R/replay/cdr-replay.jar replay.ReplayRun \
  --data $R/replay/replay.jsonl.gz --accounts $R/replay/snap/replay-accounts.json \
  --server 127.0.0.1:26272 --vendor-port 27001 --password '<回放密码>' \
  --speed 1 --wait-bind 120 --idle 120 --out $OUT/run 2>&1 | tee $OUT/replay.out

# 5. let the CDR files close (CDRFileSwitchInterval, 180 s), stop, collect
SW=$(gp CDRFileSwitchInterval); sleep $(( ${SW:-180} + 30 ))
$R/bin/a2pShut.sh || true; sleep 5
cp -r $R/cdr $OUT/cdr; cp -r $R/log $OUT/log; cp $R/bin/*.out $OUT/log/ 2>/dev/null || true
echo "done: $OUT"; cat $OUT/run/run-summary.md | head -30
```

**启动后、回放前的检查**（第一次装好时逐项看；之后看 `run-summary.md` 即可），引用部署手册第 11 节的做法：

| 检查 | 期望 |
| --- | --- |
| `ps -eo args \| grep '[-]Da2p_home='$R \| grep -o 'Dmodule=[A-Za-z0-9]*'` | 4 个模块 |
| 路由：`redis-cli -p 18386 hmget config:files:CoreEngine1:1 routing.result routingNumber.result` | `ok` |
| `grep SHARD-CHECK $R/log/CoreEngine1.log` | Core、Client 都是 `0-N`，没有 ERROR |
| `run-summary.md` 的“没有 bind 上来的通道” | 没有（或只有数据里很少用到的通道，原因见 9.1） |
| `run-summary.md` 的“客户 bind” | 失败 0 个 |

## 9. 回放的计划和常见问题

### 9.1 按这个顺序跑

| 次 | 命令 | 用来 |
| --- | --- | --- |
| A1 | `replay-once.sh A1 old` | 基线 |
| A2 | `replay-once.sh A2 old` | **旧对旧**：A1 和 A2 应该几乎一样。第 5 阶段先比 A1、A2，不一样的地方是回放本身不稳定（随机分流、时间、同号同内容的对应），先弄清楚，作为“噪声”，不算新版本的问题 |
| B1 | `replay-once.sh B1 new` | **新对旧**：比 A1 和 B1，扣掉 A1/A2 的噪声，剩下的就是新版本带来的差异 |

三次都用**同一份**数据、快照、速度；中间不要改 `conf/`、GmmsConfig。然后用第 5 阶段的对比器（《CDR回放第五阶段说明》）：

```bash
cd $R/runs
java -Xmx4g -cp $R/replay/cdr-replay.jar replay.Compare --base A1 --cand A2 --out cmp-A1-A2                       # 旧对旧：噪声
java -Xmx4g -cp $R/replay/cdr-replay.jar replay.Compare --base A1 --cand B1 --noise A2 [--rules expected.txt] --out cmp-A1-B1
```

### 9.2 看 `run-summary.md`

| 现象 | 原因和处理 |
| --- | --- |
| “没有 bind 上来的通道”有很多 | Client 没连到 27001：看 `conf/cm.cfg` 的 `OutgoingConnection` 是否都是 `127.0.0.1:27001`；ReplayRun 是否在监听（`ss -ltn \| grep 27001`）；`--wait-bind` 是否太短。少数通道没上来：这些通道在线上也可能是 `IsInit` 关着的，看 `log/MultiSmppClient1.log` |
| 客户 bind 失败（0x0E 等） | 密码不是 `--password`；`IncomingConnection` 的 `URL=` 不是 `127.0.0.1`（快照已改，确认用的是新快照）；客户在 cm.cfg 里被停用 |
| 很多 0x58（Throttled） | 客户限速（`SMSOptionIncomingThrottlingNum` 等）。`--speed` 大于 1 时更明显；先用 1 倍速 |
| “DR 比线上少”很多 | 等的时间不够（`--idle`、`--max-wait`），或第 5 步收尾太早；看 `log/` 里 Core、Server 的 DR 日志 |
| `unmatched` 很多 | 通道收到的号码后 6 位、内容对不上：网关改写了号码后几位或内容（号码规则、模板）。看是哪些客户、通道，第 5 阶段对比时会列出 |
| “没有发的”：`via MultiSmppClient` | 通道发来的消息（MO 类），客户模拟器不发，正常 |

### 9.3 回放环境和线上不同的地方（对比时要知道）

| 项 | 回放环境 | 影响 |
| --- | --- | --- |
| 时间 | 回放时的时钟 | 按时间段路由、按时间的规则会走不同的分支；尽量在和线上时间段相同的钟点开始回放，或者把这类客户单独看 |
| 携号转网（MNP）、DNS、NMG 查询 | 指到 127.0.0.1，查询失败 | 两个版本都失败，对比仍有效；依赖查询结果的路由覆盖不到（以后做 MNP 模拟器，按回放数据的 `mncmcc` 回答） |
| HTTP 客户、HTTP 通道 | 不支持（第 3 阶段 7） | 这部分消息不发 / 通道连不上 |
| 通道错误码 | 回执只有大类（第 3 阶段 4.2） | 细分的错误码映射覆盖不到 |
| 内容 | 默认脱敏 | 关键字、模板、内容黑名单覆盖不到（第 2 阶段 3） |
| 规模 | 单机、每个客户一个连接 | 多连接、多 Core 下的行为不同 |

### 9.4 回放之后

- `runs/` 里有 CDR、日志、回放数据经过网关后的内容（已脱敏），按线上数据的要求保管，对比完删除。
- 换一个时间段：线上重新做 6.2（同一把钥匙），快照没变时不用重做 6.3；回放机上换 `replay.jsonl.gz`，`runs/` 用新的标签。
- 线上配置变了（客户、通道、路由）：重做 6.3，回放机重做第 7 节，之后的 A1/A2/B1 都用新快照。

## 10. 检查清单

- [ ] 回放机单独一台，安全组出方向拒绝（1.1）
- [ ] Redis 3 个实例、MySQL `gmms_replay` 和表（2）
- [ ] `Gmms/WEB-INF/lib` 依赖 jar；`jars/a2p-old.jar`（md5 和线上一致）、`jars/a2p-new.jar`（5）
- [ ] `env-conf/`、`target.properties`（4）
- [ ] 线上：画像“只有后半段”很少；回放数据；快照退出码 0；钥匙没拷走（6）
- [ ] 快照装上，核对通过（7）
- [ ] A1、A2（旧对旧）、B1（新）三次回放，`runs/` 下各有 `run/`、`cdr/`、`log/`、`env.txt`（8、9）
