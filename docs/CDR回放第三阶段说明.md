# CDR 回放第三阶段：客户模拟器和通道模拟器

> 日期：2026-12-11。《CDR回放对比测试设计》第 7 节的第 3 阶段：按第 2 阶段的回放数据，扮演客户发消息、扮演通道按线上的结果回应，记录每条消息在这次运行里的经过，给第 5 阶段对比用。先做 SMPP。
> 工具：`tools/cdr-replay` 的 `replay.ReplayRun`（`Smpp` 是 SMPP 的编解码）。集成测试：`regression/test/it/ReplayChainIT.java`（`suites.txt`）。

## 1. 做什么

```text
回放数据 replay.jsonl.gz ─┐
replay-accounts.json ─────┤   ReplayRun
                          │   ├─ 通道模拟器：监听 --vendor-port，网关的 Client 按快照里的配置 bind 上来（按 system_id 认出通道）
                          │   │    收到 MT → 认出是哪条消息、第几次外发 → 按线上这次外发的结果回 submit_sm_resp，成功的按线上的延迟回 DR
                          │   └─ 客户模拟器：按客户的账号 bind 网关的 Server，按 t（可以加速）发 MT，收 submit_sm_resp、DR、MO
                          └─► run.jsonl（每条消息的经过）、run-summary.md
```

一次运行对着一个网关（第 4 阶段的回放环境）；旧版本、新版本各跑一次，用同一份回放数据和同一个配置快照。

## 2. 用法

```bash
java -cp cdr-replay.jar replay.ReplayRun --data replay.jsonl.gz --accounts snap/replay-accounts.json \
    --server 回放环境Server的地址:端口 --vendor-port 27001 [--password replay] [--speed 1] [--window 100] \
    [--wait-bind 60] [--idle 60] [--max-wait 秒] --out run目录
```

| 选项 | 作用 |
| --- | --- |
| `--vendor-port` | 通道模拟器监听的端口：配置快照（`ConfigSnapshot --smpp-port`）里所有通道都连到这里 |
| `--password` | 快照里的回放密码（客户 bind 用；通道模拟器不检查密码） |
| `--speed` | 回放速度，2 = 两倍速：发送的间隔、通道回 DR 的延迟都除以它。**加速后流控、限速的行为会不同** |
| `--window` | 每个客户还没收到 submit_sm_resp 的 MT 最多几条 |
| `--wait-bind` | 开始发之前等数据里用到的通道 bind 上来的秒数（等不到的在结果里列出） |
| `--idle`、`--max-wait` | 发完之后：数据里有 DR 的消息都收到了，或者这么多秒没有任何事件，或者到了最长时间（默认：线上最长的 DR 时间 ÷ 速度 + 2 分钟），就结束 |

## 3. 客户模拟器

| 项 | 做法 |
| --- | --- |
| 账号 | `replay-accounts.json` 的客户：按 ssid 找 system_id，密码 `--password`；每个客户一个 TRX 连接（第一次要发的时候 bind） |
| 哪些消息 | `kind: mt`、接入模块是 Server 的（`via` 含 `Server`）。接入模块是 MultiSmppClient 的（通道发来的）、没有账号的客户、bind 失败的：不发，结果里写原因 |
| submit_sm | 发送方和 TON/NPI（`fromTon`；数字号码 NPI 1）、号码、`registered_delivery`（`dr`）、`priority`、有效期和定时（相对时间格式）、内容 |
| 编码 | CDR 的 ContentType：Unicode → data_coding 8（UCS2）；ISO-8859-1 → 3；其他（ASCII 等）→ 0（GSM 7-bit，不打包），内容不能用 GSM 表示时用 3 |
| 长短信 | 数据里有 `parts`（客户原来分段发的）：按原来的段，UDH 8 位参考号；没有 `parts`：一条发（超过 254 字节用 message_payload） |
| 收 | submit_sm_resp：记状态和网关的 message_id；DR（esm_class 4）：按回执里的 `id` 找回是哪条消息，记 `stat`、`err`、时间；其他 deliver_sm 记为收到的 MO；都回 deliver_sm_resp；每 30 秒 enquire_link |

## 4. 通道模拟器

### 4.1 认出是哪条消息

网关外发时 msgId 换了，号码前缀可能被改写（比如加国家码），所以：

1. **号码的后 6 位**：脱敏换掉的是号码后面的部分，网关改写前缀时这部分不变；
2. 在这个号码已经发出的消息里，**内容**（只比字母和数字，不受编码影响）包含收到的这一段的；
3. 其中**这一段还在等外发**的（这一段在数据里的外发次数比已经收到的多）最早的一条；
4. 内容都对不上时，取这个号码最早的一条；号码也对不上，记为 `unmatched`。

### 4.2 回什么

每条消息的每一段（`seq`）单独数：这一段第 n 次到通道，就看数据里这一段的第 n 次外发。**只数通道回过的外发**：`2240`（模板替换失败）、`2260` 这类网关自己判的失败不会到通道，不算。

| 情况 | submit_sm_resp | DR | 结果里的 `match` |
| --- | --- | --- | --- |
| 数据里有第 n 次，而且是这个通道 | 线上的状态换回 SMPP 的 command_status（`SMPPRespStatus.getGmmsStatus` 反过来：2300→0x45、2500→0x11、2600→0x58、2120→0x0B 等） | 线上这次外发的通道 DR：状态换成回执的 `stat`（`DrErrorConfig.stateOf`：104xx→UNDELIV、105xx/107xx/108xx→REJECTD、102xx→EXPIRED 等），延迟按线上（÷ 速度）；线上没有 DR 就不回 | `data` |
| 数据里第 n 次是别的通道（新版本路由不同） | 成功 | 线上最后给客户的 DR 状态，0.5 秒后 | `route-differs` |
| 数据里没有第 n 次（多了重试、改道） | 成功 | 同上 | `extra` |
| 认不出 | 成功 | 不回 | `unmatched` |

DR 回执的 `err`：DELIVRD 是 `000`，其他是 `001`。**CDR 里没有通道原来的错误码**，所以靠通道错误码映射出来的细分状态（10402、10800 欠费等）在回放里会变成大类（10400、10500）；新旧两次回放用的是同样的回执，对比仍然有效，只是这类映射规则覆盖不到。

MO（`kind: mo`）：在数据的时间，从这个通道的一个连接发 deliver_sm。

## 5. 输出

`run.jsonl`：第一行是这次运行（开始时间、网关、速度、回放数据的说明、没有 bind 上来的通道）；每条消息一行：

```json
{"kind":"result","id":"r1","type":"mt","cust":8891,"sentAtMs":427,"resp":[0],"gwIds":["…"],
 "vendor":[{"sys":"rva","ssids":[81],"seq":1,"n":1,"status":2500,"match":"data","from":"Brand","to":"8613811110001","atMs":427},
           {"sys":"rvb","ssids":[82],"seq":1,"n":2,"status":0,"match":"data","from":"Brand","to":"8613811110001","atMs":512}],
 "drs":[{"stat":"DELIVRD","err":"000","atMs":910}]}
```

（`ReplayChainIT` 里 r1 的实际结果：RVA 按线上回 2500，网关改道到 RVB，客户收到 DELIVRD。）认不出的通道 MT、客户收到的认不出的 DR 是 `kind: unmatched`；客户收到的 MO 是 `kind: mo-received`。

`run-summary.md`：发出、submit_sm_resp 成功和失败、收到 DR、DR 比线上少、最后一条 DR 和线上相同/不同、没发的原因、通道收到的按 `match` 分类、网关回客户的 command_status 分布。

## 6. 测试

| 测试 | 内容 | 结果 |
| --- | --- | --- |
| `ReplayRun --selftest` | 程序里带一个很小的“网关”（收客户的 MT，转给通道，失败换下一个通道，DR 转回客户）：改道（第一个通道按数据回 2500）、UCS2、网关自己的 2240 不算外发、长短信两段各自对上、没有账号的客户、通道发来的消息不发、没有认不出的、汇总、状态映射 | 9 项通过 |
| `ReplayChainIT`（回归，`it-mod:CoreEngine1`） | 真的 Server、Core、Client 各一个进程（同 `PathChainIT`），运行时编译 `tools/cdr-replay` 的源码，`ReplayRun` 扮演客户 RCUST 和通道 RVA、RVB；四条 MT：改道、失败 DR、长短信、UCS2 | A 上 10 项通过：RVA 按数据回 2500 后网关改道到 RVB，对上第二次外发；客户收到 DELIVRD / UNDELIV；长短信客户分两段发，Core 重新拆成两段，各自对上；UCS2 对上；没有认不出的；Core 的 CDR 里 r1 的两次 OUT_SUBMIT 是 81、82 |

`ReplayChainIT` 第一次长短信没过：测试通道的配置没有开拆分（`SupportMsgSplit`、`ChlMsgSplit` 等），Client 把 240 个字符作为一条发出，通道只收到一段（模拟器把它正确对到第一段）。这是网关按配置的行为，不是模拟器的问题——这类差异正是回放对比要发现的。测试通道加上拆分的配置后通过。

## 7. 限制和第 4 阶段要做的

| 项 | 说明 |
| --- | --- |
| 回放环境 | 第 4 阶段：按配置快照起一套网关（旧版本、新版本各一次），Redis、MySQL 清空，`ReplayRun` 连上去；跑“旧对旧”看稳定性 |
| HTTP 客户、HTTP 通道 | 没做：`via` 不是 Server 的消息跳过；快照里 HTTP 通道指到 `--http-port`，要按各通道的协议模板回应 |
| 每个客户一个连接 | 线上可能多个连接、不同的 bind 方式；按连接限速、按连接分配的行为会不同 |
| 加速 | `--speed` 大于 1 时流控（`SMSOptionIncomingThrottlingNum` 等）会拦下一部分；两次回放速度相同，对比仍有效，但和线上不同 |
| 同号同内容的多条消息 | 按发出的先后对应，同时在途时可能对错（对比时按 msgId 看客户侧，影响通道侧的 `match`） |
| 通道错误码 | 见 4.2：细分状态变成大类 |
| 一个通道的多个块用同一个 system_id | 都算这个通道（`ssids` 列出全部） |
