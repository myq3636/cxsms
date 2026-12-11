# CDR 回放第二阶段：回放数据、脱敏、配置快照

> 日期：2026-12-11。《CDR回放对比测试设计》第 7 节的第 2 阶段。两个工具：`replay.CdrExtract`（从 CDR 取出消息、脱敏，写成回放数据）和 `replay.ConfigSnapshot`（把线上配置改成回放环境能用的，并检查不会连到外面）。第 3 阶段的客户模拟器、通道模拟器读这两样东西。
> 工具在 `tools/cdr-replay/`（`build.sh` 编译成 `cdr-replay.jar`，JDK 11 及以上；用法见 `README.md`）。第 1 阶段的 `CdrProfile` 也改到这里，三个工具共用 CDR 的解析（`replay.Cdr`）。

## 1. 整体

```text
线上（CDR 所在的机器）                                   回放环境
  CDR ──CdrExtract（--key，脱敏）──► replay.jsonl.gz ───────────► 第 3 阶段的客户、通道模拟器
  conf/、GmmsConfig ──ConfigSnapshot──► 快照目录 ──检查干净──────► 回放环境的 a2p（旧版本、新版本各一次）
```

- **脱敏在线上做**，钥匙（`--key`）留在线上；带出来的只有脱敏后的回放数据和配置快照。
- 配置快照里的密码都换成了回放密码，但快照里仍有客户、通道的名称和 system_id；回放数据里有客户、通道的 ssid 和名称类的发送方。按线上数据的要求保管。

## 2. 回放数据（`replay.CdrExtract`）

### 2.1 用法

```bash
java -cp cdr-replay.jar replay.CdrExtract --new-key key.hex          # 第一次：生成钥匙（只有自己能读）
java -cp cdr-replay.jar replay.CdrExtract --key key.hex \
    --from "2026-12-10 10:00" --to "2026-12-10 11:00" \
    [--content mask|keep|length] [--keep-digits 7] [--sample N] [--per-stratum N] \
    --out replay.jsonl.gz  <整个集群所有 Core 的 CDR 文件或目录>
```

- 和第 1 阶段一样，**要一个集群所有 Core 的 CDR**，文件要比时间段前后多一段。
- `--per-stratum N`：分层抽样，每个“客户 × 外发的通道 × 经历”最多 N 条（设计 7.1）。A 的测试数据：760 条、21 层，`--per-stratum 2` 后 39 条。

### 2.2 格式（JSON Lines，按收到的时间排序）

第一行是说明：

```json
{"kind":"header","version":1,"from":"…","to":"…","messages":760,"mt":760,"mo":0,"content":"mask","keepDigits":7,"keyId":"16180700","sample":1,"perStratum":0,"files":322,"lines":2236,"created":"…"}
```

`keyId` 用来区分是不是同一把钥匙脱敏的（同一把钥匙，同一个号码脱敏后相同；不能从它算出钥匙）。

每条 MT（实际的一条，A 上改道的消息，已脱敏）：

```json
{"kind":"mt","id":"9985_179687122111710010","t":125621160,"at":"2026-12-10 10:53:41.160","cust":9985,"via":"MultiSmppServer",
 "from":"JXSMS","fromTon":"1","to":"1324333","ctype":"ASCII","text":"Hkbp nqwqokdxoqqt wttz kj 643800. …","dr":true,"pri":1,
 "validitySec":165600,"serviceType":"0","sarTotal":1,
 "attempts":[{"ssid":661,"status":0,"statusText":"Success","afterMs":2411,"seq":1,"retry":false,"outFrom":"JXSMS","outTo":"1324333",
              "vendorDr":{"status":10400,"statusText":"Undeliverable for Delivery Report","afterMs":5778}},
             {"ssid":141,"status":0,"statusText":"Success","afterMs":8191,"seq":1,"retry":false,"outFrom":"JXSMS","outTo":"1324333",
              "vendorDr":{"status":10000,"statusText":"Delivered","afterMs":1}}],
 "inDr":[{"status":10000,"statusText":"Delivered","afterMs":8289,"fake":false}],
 "ooperator":9985,"roperator":0,"pattern":"IN_SUBMIT → OUT_SUBMIT → OUT_DELI_REP → OUT_SUBMIT → OUT_DELI_REP → IN_DELI_REP"}
```

| 字段 | 来源 | 给谁用 |
| --- | --- | --- |
| `id` | 线上的 MsgID | 对比时找回线上的记录 |
| `t`、`at` | 收到消息的时间：相对 `--from` 的毫秒数；绝对时间 | 客户模拟器按 `t` 控制节奏 |
| `cust`、`via` | 客户 ssid；接入的模块（`MultiSmppServer`、`MultiSmppClient` 等） | 客户模拟器用哪个账号、哪种协议 |
| `from`、`fromTon`、`to`、`ctype`、`text`、`dr`、`pri`、`validitySec`、`scheduleSec`、`serviceType` | `IN_SUBMIT` 那一行 | 客户模拟器发的消息 |
| `sarTotal`、`parts` | 段数；客户分段发来时每段（`IN_SUBMIT_PARTIAL`）的序号、总数、参考号、内容 | 长短信按原来的分段发 |
| `attempts` | 每次外发（`OUT_SUBMIT`，按时间）：通道、submit 的状态、距收到的毫秒数、段号、重试标志、外发的发送方和号码（改写后）、改写后的内容（和收到的不同时才有 `outText`）；这次外发的通道 DR（`vendorDr`：状态、距这次外发的毫秒数） | 通道模拟器按第几次外发回 submit_sm_resp 和 DR（设计 4.2）；对比的“线上结果” |
| `unrouted` | 通道为 0 的 `OUT_SUBMIT`（没有路由到通道就失败）；找不到对应外发的通道 DR（`orphanDr`） | 对比 |
| `inDr` | 给客户的 DR：状态、距收到的毫秒数、假 DR 标志 | 对比 |
| `mncmcc`、`ooperator`、`roperator` | 线上查到的运营商 | 第 3 阶段的 MNP 查询模拟器按它回答（设计 4.1） |
| `pattern` | CDR 类型的顺序 | 分层、报告 |

MO（`kind: "mo"`）：`vendor`（发来的通道）、`cust`（给的客户）、内容、`delivered`（`OUT_DELI` 的状态和时间）。通道模拟器按它发 MO。

**通道 DR 对应哪次外发**：同一个通道、时间在它之前、还没有 DR 的最后一次外发；找不到时挂到同一个通道的最后一次，再找不到记为 `orphanDr`。

## 3. 脱敏（`replay.Masker`）

用 HMAC-SHA256 和钥匙：同一个号码每次脱敏都一样（同一号码的多条消息之间的关系保留），没有钥匙推不回去。

| 内容 | 做法 | 原因 |
| --- | --- | --- |
| 接收号码、外发后的号码 | 前 `--keep-digits`（默认 7）位不变，后面的数字换掉，长度、`+` 不变 | 国家码、号段要用于路由、号码规则、MNP |
| 发送方 | 字母、短号码（≤ 6 位）不变；更长的数字号码按号码处理 | 路由、发送方改写规则看它 |
| 内容 `--content mask`（默认） | 每个字母换成同类的字母（ASCII 大小写、同一个 Unicode 区：中文还是中文，西里尔字母还是西里尔字母），数字换成数字；空格、标点、符号、GSM 7-bit 的非 ASCII 字母（é、Δ 等）不变 | 长度、编码（GSM / UCS2）、段数不变；按每条消息、每个位置算，长短信的各段脱敏后正好是整条脱敏后的对应部分 |
| `--content keep` | 原样 | 内容过滤、模板、关键字规则要原文时（只在受控的环境里用） |
| `--content length` | 只保留长度和编码（字母变 `x`，非 ASCII 字母变“中”） | 最严格 |

**mask 的影响**：按关键字、模板（`contentTemplate.cfg`、模板替换）、内容黑名单处理的消息，脱敏后的结果会和线上不同；回放时新旧两个版本用同一份脱敏数据，对比仍然有效，只是这些功能覆盖不到。要覆盖它们就用 `keep`（设计待确认 1）。

## 4. 配置快照（`replay.ConfigSnapshot`）

### 4.1 用法

```bash
java -cp cdr-replay.jar replay.ConfigSnapshot --conf /usr/local/a2p/conf --gmms /usr/local/a2p/Gmms/GmmsConfig.properties \
    --out snap --sim-host 127.0.0.1 --smpp-port 27001 --http-port 27080 \
    --target target.properties [--env-conf 回放环境的conf] [--password replay] [--allow h1,h2]
# 退出码 0：写好了、检查干净；1：写好了，但有不允许的地址（报告里列出），这个快照不能用；2：参数不对
```

### 4.2 做了什么

| 步骤 | 内容 |
| --- | --- |
| 复制 | `conf/` 下 gateway 读的文件（`.cfg`、`.xml`、`.properties`、`.conf`、`.dat` 等，`*_routingInfo.cfg`）。备份不复制：`cm.cfg.20190108`、`GmmsConfig.properties.bak`、`.swp`、名字里有 back/bak/old/tmp 的目录（`backconf/`）等，报告里列出 |
| 回放环境自己的文件 | `a2p_modules.conf`（哪台机器跑哪些模块）、`ModuleManagement.xml`、`log4j2.xml`、`gmmsconfig/`（按机器的 GmmsConfig）、`ssl/`：从 `--env-conf` 取，不用线上的；没给就不放 |
| cm.cfg | 通道的 `OutgoingConnection` 里 `URL=`、`Port=` 改成模拟器；客户的 `IncomingConnection` 里 `URL=`（允许的来源地址）改成模拟器的地址（2026-12-11 第 4 阶段补上，自检 CS-13）；HTTP 通道的 `ChlURL` 改成 `http://模拟器/{块名}{原路径}`（模拟器按块名认出通道）、`ChlPort`；所有 `password=`、`Authkey` 等密码类改成回放密码；system_id（`UserName`）不变 |
| XML 模板 | 里面的 http 地址改成模拟器（`DOCTYPE`、`xmlns` 不动） |
| GmmsConfig | `Gmms/GmmsConfig.properties` 和 `conf/` 里其他 GmmsConfig 的副本：按 `--target` 设置（回放环境的 Redis、MySQL、本机地址）；`--target` 没有的密码类清空；`mnpqueryurl` 指到模拟器；`MailHost` 指到本机 |
| **地址检查** | 快照里所有文本文件（跳过注释），找 IPv4、URL 的主机、连接串的 `URL=`/`IP=`/`Host=`；不是模拟器、本机、`--target` 里的地址、`--allow` 的，**都列出来，退出码 1** |
| 输出 | `conf/`、`Gmms/`、`snapshot-report.md`（只写文件名、行号、配置项名，**不写值**）、`replay-accounts.json`（通道、客户的块名、ssid、角色、协议、system_id、bind 方式、连接数，给模拟器用；没有密码）。目录只有自己能读 |

`target.properties.example` 列出了 GmmsConfig 里所有带地址的项（本机、Redis、MySQL），复制一份改成回放环境的值。

### 4.3 在 A 上的结果（用 A 的配置代替线上）

| 次 | 结果 |
| --- | --- |
| 第一次（`--target` 只有 Redis、MySQL 6 项） | 检查**不通过**，88 处：GmmsConfig 的 `ServerIP`、`ServiceIP`、`ScreenedIPs`、`DNSAddress`、`NMGAddress`、Redis 从库和 submit/report 的主机、`DS_ccb_URL`、`DS_backupgmms_URL`；`conf/` 里另外两份 GmmsConfig（`conf/GmmsConfig.properties`、`conf/gmmsconfig/{IP}.properties`）；`a2p_modules.conf`、`ModuleManagement.xml` 里两台机器的地址。据此改了工具：GmmsConfig 的副本一起改；回放环境自己的文件从 `--env-conf` 取；加了 `target.properties.example` |
| 改后（`--target` 用例子，23 项） | **检查干净**。cm.cfg：27 个通道连接改到模拟器，1 个 HTTP 通道，55 个密码和 Authkey；复制 75 个文件，71 个备份和杂项没复制；`replay-accounts.json`：27 个通道连接、15 个客户连接，都是 SMPP |

检查找出的每一处都是真的要处理的地址，没有误报；这正是它的用处：线上配置里的地址各式各样，**不靠记住有哪些项，而是靠最后检查一遍**。

## 5. 测试

| 工具 | 自检（`--selftest`） | 在 A 上 |
| --- | --- | --- |
| `CdrProfile` | 9 项 | 第 1 阶段 |
| `CdrExtract` | 11 项：时间段、没有开头的消息、备份路由的两次外发和 DR 的对应、号码保留 7 位、内容长度和标点不变、长短信各段和整条一致、西里尔字母、通道 0、keep 模式、各模式号码都脱敏、同号同码、GSM 字母不变 | 12-09、12-10 的 CDR：322 个文件、2236 行、760 条 MT，经历的分布和第 1 阶段的画像一致；分层抽样 21 层、39 条；改道、长短信、通道 0 的消息字段都对 |
| `ConfigSnapshot` | 12 项：通道连接、密码、HTTP 通道、XML、GmmsConfig、备份、检查、报告没有值、账号、`--allow`、GmmsConfig 副本、环境文件 | 第 4.3 节 |

A 上的测试目录（钥匙、快照、回放数据）测完已删除。

## 6. 还没做的、第 3 阶段要注意的

| 项 | 说明 |
| --- | --- |
| HTTP 客户、HTTP 通道 | 回放数据有 `via`，快照里 HTTP 通道指到模拟器的 http 端口；模拟器要按各通道的协议模板回应（第 3 阶段先做 SMPP） |
| 接入模块是 MultiSmppClient 的 `IN_SUBMIT` | 通道发来的消息，客户模拟器发不了，第 3 阶段先跳过 |
| 客户的 IP 白名单（GmmsConfig `ScreenedIPs` 等） | 快照里按 `--target` 设置；回放的客户模拟器在白名单里 |
| 一天的数据量 | `CdrExtract` 把时间段内的消息都放在内存里：按小时分批取，或用 `--sample`、`--per-stratum` |
