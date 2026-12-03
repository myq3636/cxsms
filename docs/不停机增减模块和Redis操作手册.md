# 不停机增减模块和 Redis 操作手册

> 日期：2026-12-01。适用：《两台机器全新部署手册》的部署（A 172.19.4.38、B 172.19.4.39，只有 conf 由 A 经 NFS 共享，`Gmms/`（GmmsConfig、jar）每台一份，模块所在机器由 `conf/a2p_modules.conf` 第 10 列 host 决定，NodeID A=1、B=2）。
>
> 依据：《模块动态扩缩容设计》（第 12、17 节）、《模块动态扩缩容预发演练手册》、《扩容操作手册》（停机做法）、《Redis多主分片设计》、《共享conf按机器启动模块设计》，以及 2026-12-01 按代码核对的结果（第 9 节的 Redis 部分）。
>
> **验证状态**：模块的不停机增减（`a2pctl`）在本机回归里有覆盖（`ModuleRegistryIT`、`ModuleOpsIT`、`DrainCoreIT`、`DrainClientIT`、`DrainServerIT`、`DrTransferIT`、`ShardPlanCheck`），**两台机器上还没有走过一遍**，预发演练手册的执行记录也还是空的。线上第一次使用前，按第 12 节在测试环境演练。

## 0. 能做什么、不能做什么

| 操作 | 不停服务 | 怎么做 | 章节 |
|---|---|---|---|
| 增加 / 删除 Core | ✓ | `a2pctl add` → 启动 → `resume`；`a2pctl remove` → 停进程 → `resume` | 3、4 |
| 增加 / 删除 SMPP Client | ✓（通道连接数会变） | 同上 | 5、6 |
| 增加 / 删除 SMPP Server | ✓（被删 Server 上的客户要重连） | 同上，加负载均衡 / 客户地址的变更 | 7、8 |
| 把模块从一台机器挪到另一台 | ✓ | 新名字先加后删 | 9 |
| 模块崩溃后从集群删掉 | ✓ | `remove --force`（Server 先 `drain-dr`） | 10 |
| MQM 增减 | ✓（主备，不分片） | 清单加 host 行，直接启动 / 停止 | 7.4 |
| Redis 改内存上限等参数 | ✓ | `CONFIG SET` + `CONFIG REWRITE` | 11.1 |
| Redis 重建 / 新增从库（地址不变） | ✓ | `REPLICAOF` | 11.2 |
| Redis 从库换地址 | ✓（要滚动重启全部模块才生效） | 改 GmmsConfig，逐个重启 | 11.3 |
| Redis 计划内主从切换 | **不能保证无损**，要短暂停止接收 | 停收、清空、提升从库、`SWITCH_REDIS` | 11.4 |
| Redis 主库宕机 | 手工切换，**会丢主库上还没复制到从库的数据** | 同上（不等清空） | 11.5 |
| submit / report MQ 主库个数增减（2 ↔ 4 ↔ 8） | **不能**，要停止接收、清空积压、全部模块一起重启 | 《扩容操作手册》第 5 节 | 11.6 |
| `TotalShards` 改变 | **不能**，同上 | — | — |

## 1. 一次性准备：开启模块注册表

`a2pctl` 只在 `ModuleRegistryEnable=true` 时可用。测试环境现在是关的（默认）。开启一次就行，之后所有增减都不停机。

### 1.1 NodeID：A=1、B=2

约定：**NodeID 是机器号**，同一台机器上的模块相同，不同机器不同（《模块动态扩缩容设计》2.8）。两处要一致：

- 共享的 `conf/a2p_modules.conf` 第 5 列：A 的行写 1，B 的行写 2（启动脚本作为 `-DNodeID` 传给进程，优先）；
- 各机器自己的 `Gmms/GmmsConfig.properties` 的 `NodeID`：A 写 1，B 写 2（GmmsConfig 每台一份，《两台机器全新部署手册》9.8）。

`a2pctl add` 的 `--node-id` 写目标机器的号（A 1、B 2）。用到 NodeID 的地方：消费者名（`core-mt-router-{NodeID}` 等）、Server 的 DR 消费组 `ServerDrToCustomerGroup_{NodeID}`、注册表的“同名模块在另一个 NodeID 上运行时拒绝启动”、按机器发控制命令（`RELOAD_xxx@1`）、`config:files:{模块}:{NodeID}` 等 Redis key。

**从 0 改成 1、2（现有的测试环境）**：和开启注册表放在同一轮滚动重启里（1.3）。改了之后：

- 消费者名变了：旧名下待确认的消息由自动重投在 `RedisStreamAutoClaimIdleMs`（60 秒）后接手（已有用例）；
- Server 的 DR 消费组换成 `ServerDrToCustomerGroup_1` / `_2`，新组从流的开头读。Server 处理完一条 DR 就在同一个 Lua 里 `XACK` + `XDEL`，所以流里只剩没读过的和读了还没确认的；后一种会再发一次给客户（在“DR 最多重发一次”之内）。优雅停止（`a2pStop.sh`）时正在处理的 DR 会先处理完，所以通常只有几条；
- 旧消费组 `ServerDrToCustomerGroup_0` 留在 DR 流上不用了，不影响；
- `config:files:{模块}:0` 等旧 key 不再更新（检查命令要用新的 `{模块}:{NodeID}`）。

### 1.2 `a2pctl` 命令

在 A 或 B 上都能运行（读本机的 GmmsConfig，共享的 cm.cfg、`a2p_modules.conf`；所以两台的 GmmsConfig 要一致，先 `a2pGmmsConfig.sh check`）。脚本在仓库 `tools/a2p-bin/a2pctl.sh`，两台的 `/usr/local/a2p/bin/` 各放一份（和 `a2pStart.sh` 等一起拷，《两台机器全新部署手册》）：

```bash
/usr/local/a2p/bin/a2pctl.sh status
/usr/local/a2p/bin/a2pctl.sh add CoreEngine5 --node-id 2 --dry-run
```

它用 `com.king.gmms.ha.A2pCtl`（在 `a2p.jar` 里），`-Xmx256m`，结果打印到屏幕，过程日志写 `log/A2pCtl.log`。不带参数只打印用法。工具本身不检查 `ModuleRegistryEnable`，注册表没开时不要用 `add`、`remove`。

下文写成 `a2pctl`。同一时间只能有一个操作（Redis 锁 `system:modules:lock`），另一台上同时跑会被拒绝并显示谁在操作。

### 1.3 开启步骤（不停服务）

```bash
# 1. 确认 Redis 里没有意外的分片值（有值时优先于配置文件）
export REDISCLI_AUTH=$(grep -m1 '^Redis_password' /usr/local/a2p/Gmms/GmmsConfig.properties | cut -d= -f2- | tr -d '\r')
C="/usr/local/redis-7.4.9/src/redis-cli -h 172.19.4.38 -p 8386 --no-auth-warning"
$C --scan --pattern 'system:core:shards:*'; $C --scan --pattern 'system:client:shards:*'     # 应为空
# 2. 备份
cp -p /usr/local/a2p/Gmms/GmmsConfig.properties /usr/local/a2p/Gmms/GmmsConfig.properties.bak.$(date +%Y%m%d)_reg
cp -p /usr/local/a2p/conf/a2p_modules.conf /usr/local/a2p/conf/a2p_modules.conf.bak.$(date +%Y%m%d)_reg
# 3. NodeID（1.1）：清单第 5 列 A 的行 1、B 的行 2（init 从这一列取模块的节点）
sed -i -E '/\|172\.19\.4\.38$/ s/^(1\|[^|]*\|[^|]*\|[^|]*\|)0\|/\11|/; /\|172\.19\.4\.39$/ s/^(1\|[^|]*\|[^|]*\|[^|]*\|)0\|/\12|/' /usr/local/a2p/conf/a2p_modules.conf
grep '^1|' /usr/local/a2p/conf/a2p_modules.conf | cut -d'|' -f2,5,10
# 4. 导入注册表（启用的 9 行）
a2pctl init && a2pctl status
# 5. 两台的 GmmsConfig：A 上 NodeID=1、加 ModuleRegistryEnable=true，check；B 上 pull 后把 NodeID 改成 2，check
sed -i 's/^NodeID=.*/NodeID=1/' /usr/local/a2p/Gmms/GmmsConfig.properties              # A（B 上写 2）
echo 'ModuleRegistryEnable=true' >> /usr/local/a2p/Gmms/GmmsConfig.properties          # A
/usr/local/a2p/bin/a2pGmmsConfig.sh check                                              # A
/usr/local/a2p/bin/a2pGmmsConfig.sh pull 172.19.4.38 && sed -i 's/^NodeID=.*/NodeID=2/' /usr/local/a2p/Gmms/GmmsConfig.properties && /usr/local/a2p/bin/a2pGmmsConfig.sh check   # B
# 6. 逐个重启（每个在自己的机器上，一个起来、日志正常后再下一个）
#    顺序：MQM → Core → Client → Server；Server 重启时它的客户会断开重连到另一个 Server
/usr/local/a2p/bin/a2pStop.sh CoreEngine1 && /usr/local/a2p/bin/a2pStart.sh CoreEngine1
grep -h 'MODULE-REG' /usr/local/a2p/log/CoreEngine1.log | tail -2      # [MODULE-REG] version N in use
```

检查：所有模块日志 `[MODULE-REG] version N in use` 的 N 一致；`ps -eo args | grep -o 'DNodeID=[0-9]*' | sort | uniq -c` A 上全是 1、B 上全是 2；`a2pctl status` 里 9 个模块 `ACTIVE`、都在运行；每个 Client 到每个通道的连接数和开启前一样（分母从文件里的模块数变成 `ACTIVE` 数，两者相同）。

## 2. 通用

### 2.1 每次操作前

- 低峰；积压正常；没有 `[SHARD-CHECK]` ERROR / WARN；`a2pctl status` 没有进行中的操作。
- 先 `--dry-run`，看分配、迁移的分片数、容量变化（通道连接数、外发 TPS）。
- 目标机器的内存够：Core、Server、Client 各 2 GB 堆（实际占 2.5～3 GB），MQM 1 GB；加上 Redis 的 `maxmemory`。
- 替换模块时**先加后删**，不能删一类里最后一个 `ACTIVE` 的模块。

### 2.2 每次都要做的三件事

1. **模块清单**：新模块在共享的 `conf/a2p_modules.conf` 加一行，**第 10 列写目标机器的 IP**（没有 host 的行两台都不会起）。删掉的模块在 `REMOVED` 之后把这行注释掉（2.5）。
2. **GmmsConfig 按名字的项**：新 Server、Client 要有自己的 `{模块名}.*` 项（第 5、7 节），启动前加进 GmmsConfig。**GmmsConfig 每台一份，两台都要加**（在一台加，`a2pGmmsConfig.sh check`，另一台 `pull` 再 `check`）。加新 key 不影响正在运行的模块。
3. **分片写回配置**：`a2pctl resume` 结束时打印 `CoreShard.*` / `ClientShard.*` 行，改进 GmmsConfig，**两台都改**（同上，改一台后 `pull`）。Redis 里的值优先，所以不改也能跑，但以后关掉注册表、或 Redis 数据丢了时会按文件分配。

### 2.3 关键日志、命令

| 日志 | 含义 |
|---|---|
| `[MODULE-REG] version N in use` | 所有模块的 N 应一致 |
| `[MODULE-REG] X is JOINING` | 新 Core 还不读结果、入向 DR、hold |
| `[SHARD-MOVE] s from -> to`（`a2pctl` 输出） | 一个分片迁完 |
| `[DRAIN] ...` | 下线各阶段 |
| `[SHARD-CHECK] ERROR ... owned by no node` / `WARN ... more than one node` | 分片没人读 / 重叠，`a2pctl` 运行之外出现都要处理 |
| `[MODULE-OWNER] ... is already running in ...` | 同名模块已在别处运行，新进程退出 |
| `[DR-TRANSFER]` | Server 崩溃后 DR 转移结果 |

```bash
a2pctl status
for k in $($C --scan --pattern 'system:shards:*' | sort); do echo "$k = $($C get $k)"; done   # 实际分片
for k in $($C --scan --pattern 'system:module:owner:*' | sort); do echo "$k = $($C get $k)"; done
$C hgetall module:drain:<模块>                                                               # 下线进度
```

### 2.4 迁移要多久

`TotalShards=64`。一次迁一个分片，每个最多等 `ModuleShardConfirmSeconds`（30 秒）确认，分片之间隔 `ModuleShardIntervalSeconds`（10 秒），通常每个十几秒。例：3 个 Core 加到 4 个约迁 16 个分片，**约 5～10 分钟**；2 个 Client 加到 3 个约迁 21 个分片。迁移期间被迁的分片有十几秒的积压，迁完消化。

### 2.5 删除模块后的清理（每次 `REMOVED` 之后都要做）

**为什么必须清理**：`a2pctl` 只改 Redis（注册表状态 `REMOVED`、删掉 `system:{core|client}:shards:{模块}`），**不改任何文件**。文件里留着的东西会让这个模块被重新拉起来，而且是带着旧分片起来：

- `conf/a2p_modules.conf` 里这一行还启用着，所在机器以后任何一次不带参数的 `a2pStart.sh`（例如整机重启后恢复）都会把它起来；
- 被删的模块重新启动时，注册表会把它改回 `ACTIVE`（日志 WARN `[MODULE-REG] X was removed and is started again: ACTIVE`），Redis 里已经没有它的分片，它就按 GmmsConfig 的 `CoreShard.{模块}` / `ClientShard.{模块}` 取分片。这一行还在的话，这些分片已经分给了别的模块，**两个模块读同一批分片**（`[SHARD-CHECK] WARN ... owned by more than one node`），可能重复外发；同时 Client 个数变了，各通道连接数重新平分。

**步骤**（例：已删除 CoreEngine4，在 A 上；Client、Server 同样做，差别见表后）：

```bash
# 1. 确认已经 REMOVED、进程已停
a2pctl status | grep CoreEngine4                                   # REMOVED
ps -C java -o args= | grep -c '[-]Dmodule=CoreEngine4 '            # 0（在它所在的机器上）
# 2. 模块清单（共享，A 上改一次）：注释掉这一行，保留作记录
cp -p /usr/local/a2p/conf/a2p_modules.conf /usr/local/a2p/conf/a2p_modules.conf.bak.$(date +%Y%m%d)_rm
sed -i 's/^1|CoreEngine4|/#1|CoreEngine4|/' /usr/local/a2p/conf/a2p_modules.conf
/usr/local/a2p/bin/a2pStart.sh --dry-run | grep -c CoreEngine4     # 0：两台都不会再起它
# 3. GmmsConfig（每台一份，两台都改）：删掉它的分片行和按名字的项，其余模块的分片按 resume 最后打印的改
G=/usr/local/a2p/Gmms/GmmsConfig.properties; cp -p $G $G.bak.$(date +%Y%m%d)_rm
sed -i '/^CoreShard\.CoreEngine4[ =]/d; /^CoreEngine4\./d' $G
grep -E '^(CoreShard|ClientShard)\.' $G                            # 和 resume 打印的一致，覆盖 0-63、不重叠
/usr/local/a2p/bin/a2pGmmsConfig.sh check                          # A；然后 B 上 pull 172.19.4.38、check
# 4. Redis 里不该还有它的分片值和运行标记
$C get system:core:shards:CoreEngine4                              # (nil)，a2pctl 已删
$C get system:module:owner:CoreEngine4                             # (nil)，正常停止时删除；kill -9 后 60 秒内过期
$C --scan --pattern 'system:shards:*:CoreEngine4:*'                # 空，心跳停后自动过期
# 5. 检查：所有模块 [MODULE-REG] version 一致；[SHARD-CHECK] 没有 ERROR / WARN，shard owners 里没有 CoreEngine4
grep -h 'SHARD-CHECK' /usr/local/a2p/log/CoreEngine1.log | tail -2
```

| 被删的模块 | 第 3 步 GmmsConfig 要删的 | 另外要做的 |
|---|---|---|
| Core | `CoreShard.{模块}`、`{模块}.*` | — |
| SMPP Client | `ClientShard.{模块}`、`{模块}.SenderNumber` 等 `{模块}.*` | 看剩下的 Client 到各通道的连接数（按新的 Client 个数平分）没超过供应商限制 |
| SMPP Server | `{模块}.Port`、`.SystemId`、`.SenderNumber` 等 `{模块}.*`（没有分片行） | 负载均衡里已摘掉；关掉它的端口（安全组）；cm.cfg 里客户的 `SmppServerModules` 不再写它，改了的话 `RELOAD_CUSTOMER` |
| MQM | `{模块}.*`（如果有） | 至少留一个 MQM |

- GmmsConfig 改完**不用发 `RELOAD_GMMS_CONFIG`**：运行中的模块按 Redis 里的分片值工作，文件是给以后重启、或关掉注册表时用的。
- **不要手工删** Redis 的 `system:module:{模块}`（注册表里这个模块的记录）：它保存 `REMOVED` 和删除时间，用来在 `ModuleIndexRetainHours`（24 小时）内挡住同类模块用同一个编号。
- 日志（`log/{模块}*.log`、`bin/{模块}.out`）和 `run/{模块}.pid` 可以留着，按日志的保留规则清理。

**已经被误启动了怎么办**（看到 `was removed and is started again`）：马上在它所在的机器 `a2pStop.sh 模块`，进程一停它的心跳和 `system:shards:*` 就会过期，重叠随之消失；再做上面第 2、3 步，防止又被起来。它在注册表里此时是 `ACTIVE`，用 `a2pctl remove 模块 --force --dry-run` 看计划，确认不会再动其他模块的分片后去掉 `--dry-run` 执行，回到 `REMOVED`（这条恢复路径没有在测试环境验证过，执行前先 `a2pctl status` 核对）。

## 3. 增加 Core（例：CoreEngine4 放在 A）

```bash
# 1. 清单加一行（A 上改，共享）
echo '1|CoreEngine4|core|com.king.gmms.routing.DeliveryRouter|1|core|10|||172.19.4.38' >> /usr/local/a2p/conf/a2p_modules.conf
# 2. 看分配
a2pctl add CoreEngine4 --node-id 1 --dry-run
# 3. 注册：JOINING，分片 none
a2pctl add CoreEngine4 --node-id 1
# 4. 在 A 上启动（--dry-run 先确认只起它）
/usr/local/a2p/bin/a2pStart.sh CoreEngine4
grep -h 'is JOINING\|MODULE-OWNER\|routing' /usr/local/a2p/log/CoreEngine4.log | tail -5     # JOINING；路由加载 ok
# 5. 迁分片：一次一个，ACTIVE，打印 4 行 CoreShard.*
a2pctl resume
# 6. 把打印的 CoreShard.* 改进两台的 GmmsConfig（2.2 第 3 条）；a2pctl status 核对
```

检查：4 个 Core 都 `ACTIVE`；`system:shards:core:*` 覆盖 0-63 不重叠；CoreEngine4 的 `config:files:CoreEngine4:1` 里 `routing.result=ok`；处理量大致按分片数分布。

## 4. 删除 Core（例：CoreEngine4）

```bash
a2pctl remove CoreEngine4 --dry-run          # 分片分回其他 Core
a2pctl remove CoreEngine4                    # DRAINING → 迁分片 → WAIT_INFLIGHT → DRAINED，提示停进程
/usr/local/a2p/bin/a2pStop.sh CoreEngine4    # 在 A 上
a2pctl resume                                # REMOVED；打印 delete CoreShard.CoreEngine4
```

然后**按 2.5 清理**：清单里注释掉这一行；两台的 GmmsConfig 按打印改 `CoreShard.*`、删掉 `CoreShard.CoreEngine4` 和 `CoreEngine4.*`。删掉的名字（编号 4）24 小时内（`ModuleIndexRetainHours`）不能被另一个同类、编号 4 的名字复用。

## 5. 增加 SMPP Client（例：MultiSmppClient3 放在 B）

**先算通道连接数**：每个 Client 开 `ceil(SessionNumber / ACTIVE 的 Client 数)` 个。2 个变 3 个时，`SessionNumber=4` 的通道从 2+2=4 变成 2+2+2=6。`--dry-run` 会列出超过 `SessionNumber` 的通道并拒绝；超过供应商限制的，先改通道的 `SessionNumber`、`RELOAD_CUSTOMER`，等现有 Client 按新值重建连接，再加。

```bash
# 1. 清单（共享）、按名字的配置（两台的 GmmsConfig 都加：这里在 A 上加，然后 check，B 上 pull、check）
echo '1|MultiSmppClient3|smpp-client|com.king.gmms.client.MultiSmppClient|2|client|20|||172.19.4.39' >> /usr/local/a2p/conf/a2p_modules.conf
cat >> /usr/local/a2p/Gmms/GmmsConfig.properties <<'EOF'
MultiSmppClient3.SenderNumber=4
MultiSmppClient3.SenderQueueNumber=4
MultiSmppClient3.ExpiredMessageQueueSize=100000
EOF
# 2.
a2pctl add MultiSmppClient3 --node-id 2 --dry-run      # 看连接数、TPS 变化
a2pctl add MultiSmppClient3 --node-id 2
# 3. 在 B 上启动，人工确认到每个通道的连接都建立了（resume 不检查这一项）
/usr/local/a2p/bin/a2pStart.sh MultiSmppClient3
grep -o 'bind.*success\|RTVM1_[0-9_]*' /usr/local/a2p/log/MultiSmppClient3.log | sort -u | head
# 4.
a2pctl resume                                           # ACTIVE，打印 ClientShard.*
```

注意：通道的 `SMSOptionOutgoingThrottlingNum` 是**每个连接 / 每个节点**的限速，加 Client 后通道总外发 TPS 上升（`--dry-run` 会显示 `2x -> 3x`），供应商有总量限制的要先调。

## 6. 删除 SMPP Client

```bash
a2pctl remove MultiSmppClient3 --dry-run
a2pctl remove MultiSmppClient3      # 迁分片 → WAIT_WINDOW（等发送窗口清空）→ WAIT_DR（保持连接 30 秒收 DR）→ DONE → DRAINED
/usr/local/a2p/bin/a2pStop.sh MultiSmppClient3          # 在 B 上
a2pctl resume                       # REMOVED
```

然后**按 2.5 清理**（清单注释掉这一行；两台 GmmsConfig 删掉 `ClientShard.MultiSmppClient3`、`MultiSmppClient3.*`，其余 `ClientShard.*` 按打印改）。

连接断开后，供应商会把这些消息的 DR 从其他 Client 的连接送回。剩下的 Client 会按新的 `ACTIVE` 数增加连接（2 个 Client 时 `SessionNumber=3` 实际是 2+2=4）。

## 7. 增加 SMPP Server（例：MultiSmppServer3 放在 B，端口 16274）

```bash
# 1. 清单（共享）、按名字的配置（两台的 GmmsConfig 都加，同上）
echo '1|MultiSmppServer3|smpp-server|com.king.gmms.listener.smppserver.MultiSmppServer|2|server|40|||172.19.4.39' >> /usr/local/a2p/conf/a2p_modules.conf
cat >> /usr/local/a2p/Gmms/GmmsConfig.properties <<'EOF'
MultiSmppServer3.Port=16274
MultiSmppServer3.Asynchronous=true
MultiSmppServer3.SystemId=AicGMMSServer
MultiSmppServer3.SenderNumber=4
MultiSmppServer3.SenderQueueNumber=4
MultiSmppServer3.ExpiredMessageQueueSize=100000
EOF
# 2. 端口在 B 上没被占用：ss -ltn | grep ':16274 '；安全组放通
a2pctl add MultiSmppServer3 --node-id 2
/usr/local/a2p/bin/a2pStart.sh MultiSmppServer3                 # 在 B 上
# 3. 用测试账号直连 172.19.4.39:16274 发 MT、收 DR
# 4.
a2pctl resume                                                    # ACTIVE
# 5. 加进负载均衡，或通知客户新地址
```

Server 没有分片配置（每个 Server 读自己模块的 DR 流）。只允许连指定 Server 的客户（cm.cfg `SmppServerModules`）不受影响。

### 7.4 MQM

MQM 是主备，不分片，不用 `a2pctl`：清单加一行（host 写目标机器）直接 `a2pStart.sh`；删除时直接 `a2pStop.sh`，至少留一个。

## 8. 删除 SMPP Server

```bash
a2pctl remove MultiSmppServer3 --dry-run   # 有客户的 SmppServerModules 只允许这个 Server 时拒绝，先改那个客户
# 先从负载均衡摘掉（或通知客户换地址）
a2pctl remove MultiSmppServer3             # 拒绝新连接；每 ModuleDrainSessionIntervalMs（1 秒）断开一条会话；等 DR 清空；DRAINED
/usr/local/a2p/bin/a2pStop.sh MultiSmppServer3
a2pctl resume                              # DR 流已空：REMOVED；还有 DR：提示 drain-dr
a2pctl drain-dr MultiSmppServer3 --dry-run && a2pctl drain-dr MultiSmppServer3 && a2pctl resume
```

然后**按 2.5 清理**（清单注释掉这一行；两台 GmmsConfig 删掉 `MultiSmppServer3.*`；关端口；检查客户的 `SmppServerModules`）。

断开期间：同时连两个 Server 的客户，DR 改发到另一个 Server；只连这一个的客户，重连前 DR 还在这个 Server 的流里，断开后回 Core（11005）、重连后重发，不丢。会话多时断开全部要 `会话数 × 1 秒`。

## 9. 把模块从一台机器挪到另一台

模块名和机器不绑定在代码里，但**一个名字同一时间只能有一个进程**（`ModuleOwner`），所以用新名字先加后删。例：把 B 的 CoreEngine3 挪到 A：

1. 第 3 节加 CoreEngine4（host = A），`resume` 到 `ACTIVE`；
2. 第 4 节删 CoreEngine3；
3. 按 2.5 清理 CoreEngine3（清单注释掉这一行，两台 GmmsConfig 删掉 `CoreShard.CoreEngine3`、其余 `CoreShard.*` 按最后一次打印改）。

任何时刻都有 3 个以上 `ACTIVE` 的 Core。Server 挪机器同理，但客户地址要变，按第 7、8 节加负载均衡步骤。

**不要**直接改 host 列再在另一台起同名模块：旧进程还在时新进程会因 `[MODULE-OWNER]` 退出；旧进程停了以后新进程能起来，但那是一次停机重启（它的分片在这段时间没人读），也不经过下线流程。

## 10. 模块进程崩溃后要从集群删掉

```bash
a2pctl status                                     # 等它的心跳消失（ModuleStatusTTLSeconds，30 秒）
# Core / Client：不等下线，直接把分片迁给别的模块
a2pctl remove CoreEngine2 --force --shards-to CoreEngine1
# Server：先把流里的 DR、MO 转到别的 Server，再删
a2pctl drain-dr MultiSmppServer2 --dry-run
a2pctl drain-dr MultiSmppServer2
a2pctl remove MultiSmppServer2 --force
```

删除后同样**按 2.5 清理**；`--force` 删除的模块进程已经不在，但清单和 GmmsConfig 里的行还在，不清理的话那台机器恢复时会把它带着旧分片拉起来。

只是想重新起来就不用删：在原机器 `a2pStart.sh 模块`（本机已死进程留下的 `system:module:owner` 标记会被直接接管）；在另一台机器起要等标记过期（60 秒）并加 `--any-host`。

## 11. Redis

### 11.1 改参数（不停服务）

```bash
# 主库、从库都改，再写回配置文件
for hp in 172.19.4.38:8387 172.19.4.39:8377; do
  /usr/local/redis-7.4.9/src/redis-cli -h ${hp%:*} -p ${hp#*:} --no-auth-warning CONFIG SET maxmemory 6gb
  /usr/local/redis-7.4.9/src/redis-cli -h ${hp%:*} -p ${hp#*:} --no-auth-warning CONFIG REWRITE
done
```

- **从库的 `maxmemory` 不能比主库小**（从库不会按自己的上限淘汰，但内存会超）。
- `CONFIG REWRITE` 会改写配置文件（去掉注释的位置、合并重复项），先备份配置文件。
- `rename-command` 禁用的命令（`FLUSHALL`、`FLUSHDB`）不能用 `CONFIG SET` 改，要重启实例。

### 11.2 重建从库 / 新增从库（地址不变，不停服务）

从库地址（`host:port`）和 GmmsConfig 里写的一样时，模块不用动：

```bash
# B 上，例：8377 的数据坏了
/usr/local/redis-7.4.9/src/redis-cli -h 172.19.4.39 -p 8377 --no-auth-warning SHUTDOWN NOSAVE
mv /mnt/redisdata/8377 /mnt/redisdata/8377.bad.$(date +%Y%m%d); mkdir -p /mnt/redisdata/8377
/usr/local/redis-7.4.9/src/redis-server /usr/local/redis-7.4.9/conf/redis8377.conf      # 配置里已有 replicaof
/usr/local/redis-7.4.9/src/redis-cli -h 172.19.4.39 -p 8377 --no-auth-warning INFO replication | grep -E 'master_link_status|master_sync_in_progress'
```

全量同步时主库要做一次快照（`repl-diskless-sync yes`，不落盘，直接走网络），占主库 CPU 和网络几十秒；数据大（GB 级）时选低峰。同步期间这个主库没有可用的从库，不要同时做主从切换。

### 11.3 从库换地址（例：挪到另一台机器）

模块在**启动时**读 `Redis_*_slave*`，只在切换（`SWITCH_REDIS`）时用从库。所以：

1. 在新地址起从库（`replicaof` 指向主库），`master_link_status:up`；
2. 改两台 GmmsConfig 的 `Redis_slave_*` / `Redis_*_slaves`（主从**按顺序一一对应**，个数相同；改一台后另一台 `pull`）；
3. 逐个重启全部模块（同 1.3 第 5 步）后才生效；没重启的模块切换时还会去找旧地址——`SWITCH_REDIS` 会检查目标一侧**每个** Redis 都是 master，旧地址不是就拒绝切换，不会切到一半；
4. 全部重启完再停旧从库。

### 11.4 计划内主从切换（例：A 要维护，所有模块切到 B 的从库）

**现状（按代码核对）**：没有自动切换。`Redis_Handover_flag`、`RedisMonitor_*` 在流模式下没有作用（`RedisMonitor` 没有被启动）。切换只有手工的 `SWITCH_REDIS:master|slave` 控制命令（smsui `switchredis slave`，或 `redis-cli PUBLISH channel:gmms:control SWITCH_REDIS:slave`）：每个模块检查目标一侧的 state、所有 submit、所有 report Redis 都回答 `role:master`，才把三类连接一起切过去，并把当前一侧写进本机的 `ha/RedisStatus`。模块重启时连 state Redis 是 master 的那一侧。

**为什么不能无损**：主从是异步复制。从库提升（`REPLICAOF NO ONE`）到各模块切过去之间，模块还在往旧主库写（MT 进 stream、DR、结果），这些写入新的一侧没有：已经回了 `submit_sm_resp` 的 MT 会丢，或者 DR 丢。所以**要先停止接收、清空积压**：

```bash
# 0. 两侧复制正常：每个从库 master_link_status:up，主从 offset 相同
# 1. 停止接收：停掉两个 Server（或让客户停发），Client 侧通道的 DR 还会进来
/usr/local/a2p/bin/a2pStop.sh MultiSmppServer1      # A；B 上停 MultiSmppServer2
# 2. 等 stream 清空（MT 发完、DR 和结果处理完），积压为 0
# 3. 确认每个从库的 offset 和主库相同（INFO replication 的 master_repl_offset / slave_repl_offset）
# 4. 提升 B 上 5 个从库
for p in 8376 8377 8367 8378 8368; do /usr/local/redis-7.4.9/src/redis-cli -h 172.19.4.39 -p $p --no-auth-warning REPLICAOF NO ONE; done
# 5. 切换（发在模块正在订阅的旧 state 主库上）
/usr/local/redis-7.4.9/src/redis-cli -h 172.19.4.38 -p 8386 --no-auth-warning PUBLISH channel:gmms:control SWITCH_REDIS:slave
grep -h 'REDIS-SWITCH' /usr/local/a2p/log/*.log | tail       # 两台：每个模块 on the slave side now
# 6. 起 Server，恢复接收
# 7. 旧主库（A）改成新主库的从库：配置文件加 replicaof，重启实例（A 上原来的数据会被全量覆盖）
```

- 第 5 步有模块没切过去（日志 `not every Redis of it answers role:master`）：查是哪个 Redis 没提升，提升后**再发一次**。已经切过去的模块再收到会打 `already on the slave side`，没有影响。
- 切回来（A 维护完）：同样的步骤，把 A 的提升成主、发 `SWITCH_REDIS:master`。
- 切换后 GmmsConfig 不用改：两侧的地址都在里面，`ha/RedisStatus` 和“谁是 master”决定用哪一侧。
- `ha/RedisStatus` 在各机器本地（`/usr/local/a2p/ha`，不在共享目录），两台各自记录。
- **两台机器上没有实测过**这个流程（回归 `RedisSwitchIT` 用一个 Redis 扮演两侧，只验证了切换逻辑）。

### 11.5 Redis 主库宕机

没有自动切换，模块会一直报 Redis 连接错误（Server 收不了 MT，Core、Client 读不了 stream）。

1. 判断：只是进程挂了、机器还在 → **优先把主库原地拉起**（AOF 每秒刷盘，最多丢 1 秒），模块会自动重连；
2. 主库所在机器起不来 → 按 11.4 的第 4、5 步提升从库并切换（不能等清空）。**主库上最后约 1 秒、以及没复制过去的数据会丢**：可能有客户已收到成功响应的 MT 没发出、DR 没回。切换后对账（压测工具 / CDR / 供应商侧），必要时让客户重发；
3. 只挂了一个 MQ 主库（例如 8397）：`SWITCH_REDIS` 要求目标一侧全部是 master，所以要**把 5 个从库全部提升**一起切，不能只切一个。

### 11.6 增减 submit / report 主库个数

stream 按 ssid 内的序号轮流放在主库上（2026-12-03 以前是 `分片 % 主库数`），个数一变，同一个分片的 stream 换了实例，旧实例上的积压就没人读了。所以**不能不停机**，按《扩容操作手册》第 5 节：停止接收 → 积压清空 → 改 `Redis_*_masters` / `_slaves` → 所有模块一起重启。个数可以是 1～8 个（《分片与Redis主库个数重新设计》；2026-12-03 以前只能 2、4、8）。

## 12. 第一次在两台机器上使用前的演练（建议在测试环境做）

按《模块动态扩缩容预发演练手册》的 P0 用例，用 `routetest` 持续发流量（例 PF011 的流量，6000 TPS），每项结束后对账（不缺、不重复）：

| # | 内容 | 对应 |
|---|---|---|
| 1 | 开启注册表，9 个模块逐个重启 | 1.3；演练 A-02、A-03 |
| 2 | A 加 CoreEngine4，`resume`；再删除 | 第 3、4 节；C、D 组 |
| 3 | B 加 MultiSmppClient3，`resume`；再删除 | 第 5、6 节；E、F 组 |
| 4 | B 加 MultiSmppServer3（16274），rtmk 客户改连它；再删除 | 第 7、8 节；G、H 组 |
| 5 | `kill -9` CoreEngine3，`remove --force` | 第 10 节；I-01 |
| 6 | 用 CoreEngine4（A）替换 CoreEngine3（B） | 第 9 节；K-01 |
| 7 | 计划内 Redis 主从切换和切回 | 11.4 |
| 8 | 关掉注册表，逐个重启 | 第 13 节；L-01 |

## 13. 回退

- **单次操作**：`a2pctl cancel`。`add` 后（新模块还没分片）→ `REMOVED`，编号马上能再用；`remove` 中途 → 回到 `ACTIVE`，**已迁走的分片不还回去**，打印现在的分配（需要的话再 `add --shards` 或手工调）。
- **关掉注册表**：两台 GmmsConfig 去掉 `ModuleRegistryEnable=true`，逐个重启。之后按 `a2p_modules.conf` 和配置文件分片，但 **Redis 里 `system:*:shards:*` 的值仍优先**（所以第 2.2 节第 3 步要做），关掉后不要再用 `add`、`remove`。
- **Redis 切换**：反向切（11.4 的“切回来”）。

## 14. 可能的问题

| # | 问题 | 现象 | 处理 / 预防 |
|---|---|---|---|
| 1 | 新模块清单行没写 host | 两台都不启动（`has no host ...: not started on any machine`） | 第 10 列写目标 IP |
| 2 | 新 Server / Client 没加按名字的配置 | Server 没有端口、启动失败；Client 用默认线程数 | 启动前加 `{模块名}.*`（第 5、7 节） |
| 3a | 删除模块后没清理清单和 GmmsConfig | 那台机器以后不带参数 `a2pStart.sh`（整机重启恢复时）把它起来：注册表改回 `ACTIVE`，按 GmmsConfig 里残留的 `CoreShard` / `ClientShard` 取分片，和接手的模块重叠，可能重复外发 | 每次 `REMOVED` 后按 2.5 清理；误启动按 2.5 最后一段处理 |
| 3 | `resume` 打印的分片没写回 GmmsConfig | 平时没问题；关注册表或 Redis 的 `system:*:shards:*` 丢了后，按文件分配，和实际不一致 | 每次 `resume` 后改两台的 GmmsConfig |
| 4 | 加 Client 后通道连接数超过供应商限制 | 供应商拒绝 bind 或限流 | `--dry-run` 看清；先改 `SessionNumber` |
| 5 | 加 Client 后通道总外发 TPS 上升 | 供应商侧超速 | 限速按连接 / 节点算，先调 `SMSOptionOutgoingThrottlingNum` |
| 6 | 新 Client 连接还没建好就 `resume` | 分片迁过来后这个 Client 发不出，消息等重试 | 第 5 节第 3 步人工确认连接 |
| 7 | 迁分片时旧模块不响应（GC 停顿、卡住） | `STOPPED: ... did not confirm`，分片暂时没给新模块，积压上升 | 查旧模块；确认它已停才 `resume --force`（它恢复后可能和新模块短暂同时读，靠租约防重复） |
| 8 | `a2pctl` 被中断（Ctrl-C、ssh 断开） | 锁 60 秒后过期，操作停在当前步 | `a2pctl status` 看步骤，`resume` 继续；用 `nohup` 或 `screen` 跑 |
| 9 | 两个人在两台机器同时操作 | 后一个被拒绝，显示谁在操作 | 正常行为 |
| 10 | 删除 Server 时有客户只能连它 | `remove` 拒绝，列出客户 | 改客户的 `SmppServerModules` |
| 11 | 删除 Server 时客户长时间不重连 | 停在等待会话 / DR，`DRAINED` 迟迟不到 | 联系客户；或停进程后 `drain-dr` 再 `resume` |
| 12 | 删除 Client 时供应商不回 `submit_sm_resp` | 停在 `WAIT_WINDOW`，最长 `ModuleDrainMaxSeconds`（600 秒）；到时这些消息报 2700 | 低峰做；记录 2700 数量 |
| 13 | 在另一台机器起同名模块 | 新进程 `[MODULE-OWNER]` 退出 | 用新名字先加后删（第 9 节） |
| 14 | 刚删的模块名换个名字、同编号马上加 | 拒绝（编号保留 24 小时） | 换编号，或等过期 |
| 15 | 机器内存不够 | 新模块 OOM 退出（`ExitOnOutOfMemoryError`）或系统 swap | 加之前算整机内存（第 2.1 节） |
| 16 | 迁移期间积压峰值 | 被迁分片十几秒没人读 | 低峰做；64 个分片的操作要几分钟，不是瞬间 |
| 17 | 改 NodeID（0 → 1、2） | 消费者名、Server 的 DR 消费组换名；读了还没确认的几条 DR 会再发一次给客户 | 和开注册表放在同一轮滚动重启里（1.1、1.3）；检查命令里的 Redis key 用新的 `{模块}:{NodeID}` |
| 23 | 两台 GmmsConfig 不一致 | 分片重叠或空缺（`[SHARD-CHECK]`）；Redis / MySQL 地址不同时两台读写不同的实例；`a2pctl` 在两台上算出的结果不同 | 每次改完 `a2pGmmsConfig.sh check` 两台都是 same |
| 24 | 换 jar 只换了一台 | 两个版本同时运行 | 两台都换，核对 md5（《两台机器全新部署手册》8.2） |
| 18 | Redis 计划内切换没停收 | 切换窗口内的 MT / DR 丢失 | 按 11.4 先停收、清空 |
| 19 | 只提升了部分从库 | `SWITCH_REDIS` 拒绝（`not every Redis ... answers role:master`），模块留在原来一侧；被提升的那个从库不再复制，之后又被写进不一样的数据 | 5 个一起提升；放弃切换时把提升的那个重新 `REPLICAOF` 回去 |
| 20 | Redis 从库地址改了但模块没重启 | 切换时被拒绝 | 11.3 全部重启后再依赖新从库 |
| 21 | NFS（A）不可用 | B 上模块照跑，但 B 上读不到 conf（cm.cfg、路由、模块清单），不能启动新模块、不能重新加载；`a2pctl` 在 B 上也读不到模块清单（GmmsConfig 在 B 本地，不受影响） | A 恢复后再操作；conf 的单点仍是 A |
| 22 | 回归里已知的偶发 | `DrainCoreIT` DC-05d（接管时序）、`ModuleOpsIT` MO-08e 偶发失败，重跑通过 | 演练中出现要记录、看是否影响消息 |
