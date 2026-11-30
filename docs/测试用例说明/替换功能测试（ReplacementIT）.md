# 替换功能测试（ReplacementIT）

> 日期：2026-11-27。用例代码：`regression/test/it/ReplacementIT.java`，76 项，在 `regression/suites.txt`（it 模式，排在 CoreContentIT 后面）。
> 测发往通道之前的内容、地址处理：内容替换 `SMSOptionContentReplacementPolicy`、模板替换 `ReplaceContentByTemplate`、发送方长度控制 `SMSOptionOriNumberLenControl`、发送方替换（`senderReplacement.cfg` 的 `SenderReplacement`，客户侧和通道侧）、`…Prefix4NewMT` / `…Prefix4DRMO`、通道的发送方 / 接收号码 / 内容名单，以及改道、重发时不叠加。
> 设计和修复说明见《通道外发处理恢复与替换缺陷修复设计》。第一版（2026-11-27 上午）测出 13 项失败，修复后全部通过；第一版的结果见第 5 节。

## 1. 各功能在哪里做

| 功能 | 配在 | 在哪里做 |
|---|---|---|
| `SMSOptionContentReplacementPolicy` | 客户 | Core `MessageProcessorThread.replaceContent`，路由之后 |
| `ReplaceContentByTemplate`（+ `contentTemplate.cfg`、`SMSOptionTemplateCodeRegex`、`IsReplaceTemplateBySender`） | 路由规则 | 同上，内容替换之后；只用路由这条 MT 的那条规则的模板 |
| `SenderReplacement`，客户侧（客户 `SMSOptionAdvancedSenderReplacement`） | `senderReplacement.cfg` 里 CCBSSID 为客户的块 | Core 入向（`CoreMessageProcessor`），路由之前 |
| `SMSOptionOriNumberLenControl` | 通道 | `ChannelOutboundPreparer`，模板之后、拆分之前 |
| 通道的名单（2111 / 2112 / 2121 / 2201） | `senderactiondir`、`recipientactiondir`、`contentactiondir` 里通道 ssid 的文件，退到 `-2` | 同上 |
| `SenderReplacement`，通道侧（通道 `SMSOptionAdvancedSenderReplacement`） | `senderReplacement.cfg` 里 CCBSSID 为通道的块 | 同上 |
| `…Prefix4NewMT` | 通道 | 同上 |
| `…Prefix4DRMO` | 客户 | 回给客户的 DR 恢复客户原地址之后（`transactDR`、`DirectInDRDispatchService`） |

每次进入发往通道的处理（第一次、改走备份、从 RMQ 重发），先把内容、发送方、接收号码恢复成基准（`inTextContent`、`inSenderAddress`、`originalRecipientAddr`），再按这一次的通道做一遍。

`A2PSenderAddrReplace` / `A2PRecipientAddrReplace` 不再支持，不测。

## 2. 怎么跑、怎么判定

```
regression/run.sh ReplacementIT
cat regression/.work/results/ReplacementIT.txt
```

- 环境：测试服务器上的回归环境（JDK 17，本地 Redis 16379）。进程内启动真实的 Core（`MTStreamConsumer`、`ResultStreamConsumer`、`CoreMQMStreamConsumer`、`InboundDRStreamConsumer`），不连数据库（`RecordingStore`）。
- 客户的 MT 写进 `stream:mt:pending:{客户}:*`，看通道的出向流 `stream:mt:routed:{通道}:*` 里那条消息的内容、内容类型、长度、发送方、接收号码（就是 Client 发给供应商的）。被通道名单拒绝的，看 OUT_SUBMIT CDR 的状态码。
- 改道：通道回 2500，Core 改发备份通道。RMQ 重发：通道回 2500 写 RMQ 后，按 RMQ 的 SQL 还原消息写进 MQM 流。DR：通道接受后写一条供应商 DR，看客户的 DR 流。
- 接收号码：`8613812345678`（N13）、`8615912345678`（N15）、`85212345678`（HK）。

## 3. 配置

### 3.1 cm.cfg

通道（公共部分 `CCBSSID`、`A2PPlayerType: operator`、`Protocol: SMPP`；`retry` = `SMSOptionSubmitRetryCode: 2500`、`SMSOptionMTRetryPolicy: 1S,1S`）：

| 块 | 额外配置 |
|---|---|
| V801、V808、V809 | — |
| V802 | `SMSOptionOriNumberLenControl: (Min=8,Max=11,Suffix=00)` |
| V803 | `SMSOptionAdvancedSenderReplacement: true` |
| V804 | `ChlMsgSplit: yes`、`SMSOptionAsciiMsgSplitLen: 70`、`MsgSplitLen: 70` |
| V805 | `SMSOptionAddOriPrefix4NewMT: 00`、`SMSOptionRemoveRecPrefix4NewMT: 86` |
| V806 | 同 V804 的拆分，加 `SMSOptionAdvancedSenderReplacement: true` |
| V807 | retry |
| V815 | `CustomerTypeBySender: VIP` |
| V816 | — |
| V817 | retry，`SMSOptionAddOriPrefix4NewMT: 11` |
| V818 | `SMSOptionAddOriPrefix4NewMT: 22` |
| V819 | `SMSOptionReplaceOriPrefix4NewMT: 149118,855%4&62%4\|2000,66%4&62%4`（随机发送方） |
| V831 | 同 V819，加 `ChlMsgSplit: yes`、`SMSOptionAsciiMsgSplitLen: 70`、`MsgSplitLen: 70` |
| V832 | 同 V831，再加 retry |

客户：

| 块 | 额外配置 |
|---|---|
| R810 | `SMSOptionContentReplacementPolicy: (prefix=all,value=foo:bar\|hello^world:hi\|spam\|你好:您好);(prefix=86,value=baz:qux\|\{@phone#(\d+)\}:\{@phone#(\d+)\});(prefix=8613,value=one:two);(prefix=852,value=hk:HKG\|ab:AB)` |
| R811 | `…(prefix=all,value=price:$5\|foo:bar)` |
| R812 | `…(prefix=all,value=[0-9]{6}:******)` |
| R813 | `…(prefix=all,value=LONGWORD:0123456789012345678901234567890123456789)` |
| R814、R851 | `…(prefix=all,value=foo:foofoo)` |
| R852 | `…(prefix=all,value=([0-9]{3})[0-9]{4}:$1****)` |
| R826 | `SMSOptionTemplateCodeRegex: [A-Z]{2}[0-9]{4}` |
| R840 | `SMSOptionAdvancedSenderReplacement: true` |
| R850 | `SMSOptionAddOriPrefix4DRMO: 99` |
| R856 | `SMSOptionReplaceOriPrefix4NewMO: all, 149118` |
| R857 | `…(prefix=all,value=foo:foofoo)` |
| 其余（R820～R830、R841、R842、R845～R849、R853～R855、R858） | — |

（`…` 是 `SMSOptionContentReplacementPolicy: `。）

### 3.2 路由（都是 `A2PMainRouting`，`Priority=30`）

| 客户 | 规则 |
|---|---|
| R810～R812 | `86;852 → V801` |
| R813 | `86 → V804` |
| R814 | 主 `86 → V807`，备份 `86 → V808` |
| R820、R826 | `86 → V801`，`ReplaceContentByTemplate=T1` |
| R821 / R822 / R827 / R829 | 同上，模板 T2 / T3 / T5 / T9 |
| R823 | `(86 → V801, T86);(8613 → V801, T8613)` |
| R824 | `(86 → V801, T1);(8613 → V801，没有模板)` |
| R825 | `(Priority=30,86,Sender=SND1 → V801, T1, IsReplaceTemplateBySender=true);(Priority=31,86 → V801)` |
| R828 | 主 `86 → V807`（T1），备份 `86 → V808` |
| R830 | `86 → V802` |
| R840 | `86;852 → V801` |
| R841、R852 | `86 → V801` |
| R842、R850 | `86 → V803` |
| R845 / R846 / R847 / R848 / R853 | `86 →` V805 / V806 / V809 / V816 / V815 |
| R849 | 主 `86 → V817`，备份 `86 → V818` |
| R851 | `86 → V817` |
| R854、R856 | `86 → V819` |
| R855 | `86 → V831` |
| R857 | `86 → V832` |
| R858 | `86 → V832`，`ReplaceContentByTemplate=TL` |

### 3.3 文件

`conf/contentTemplate.cfg`：

```
[T1]
English: your code is $shortcode$ ok
UNICODE: 验证码$shortcode$

[T2]
English: sender tpl $shortcode$
Sender: TPLSENDER

[T3_a]
English: pool a $shortcode$
Sender: POOLSENDER

[T86]
English: T86 $shortcode$

[T8613]
English: T8613 $shortcode$

[T5]
UNICODE: 只有中文$shortcode$

[TL]
English: your code is $shortcode$, wwww…（90 个 w）
```

`conf/senderReplacement.cfg`：

```
[S840]
CCBSSID: 840
SenderReplacement: (PhonePrefix=86,SenderAddress=OLD1,ReplaceTo=NEW1,Ossid=840,Rssid=-1);(PhonePrefix=8613,SenderAddress=OLD1,ReplaceTo=NEW13,Ossid=840,Rssid=-1);(PhonePrefix=all,SenderAddress=all,ReplaceTo=ALLNEW,Ossid=840,Rssid=-1)

[S841]
CCBSSID: 841
SenderReplacement: (PhonePrefix=86,SenderAddress=OLD1,ReplaceTo=NEW1,Ossid=841,Rssid=-1)

[S803]
CCBSSID: 803
SenderReplacement: (PhonePrefix=86,SenderAddress=OLD3,ReplaceTo=NEW3,Ossid=842,Rssid=803);(PhonePrefix=86,SenderAddress=OLD3,ReplaceTo=NEW3X,Ossid=-1,Rssid=803)

[S806]
CCBSSID: 806
SenderReplacement: (PhonePrefix=86,SenderAddress=OLD6,ReplaceTo=NEW6,Ossid=-1,Rssid=806)
```

通道的名单：

| 文件 | 内容 |
|---|---|
| `senderactiondir/809_sender_blacklist.cfg`、`815_sender_blacklist.cfg` | `86:VBAD` |
| `senderactiondir/816_sender_whitelist.cfg` | `86:wl:VGOOD:x` |
| `recipientactiondir/809_recipient_blacklist.cfg` | `8613899999999` |
| `contentactiondir/809_content_blacklist.cfg` | `86:vendorbad` |

## 4. 用例和结果（2026-11-27，测试服务器，全部通过）

### 4.1 内容替换

| ID | 情况 | 预期 / 实测 |
|---|---|---|
| CR-01 | `foo hello world spam end` → N15 | `bar hi  end`（`^` 是空格，只写 key 删掉） |
| CR-02a | `baz hk` → N15 | 只有 86 组：`qux hk` |
| CR-02b | `baz hk` → HK | 只有 852 组：`baz HKG` |
| CR-02c | `ab` → HK，`ab:AB` | `AB`（只改大小写的规则按普通替换） |
| CR-03 | `baz one` → N13 | 86 组和 8613 组都执行：`qux two` |
| CR-04a | `code {@phone#4} end` → N15 | `code 5678 end` |
| CR-04b | 同上 → N13 | `code 5678 end`（86 组先于 8613 组，`one:two` 不会先改掉占位符） |
| CR-05 | `baz` → `+8615…` | `qux` |
| CR-06 | UCS2 `你好世界` | `您好世界`，长度 8 |
| CR-07 | `[0-9]{6}:******` | key 是正则：`code ****** end` |
| CR-08 | `price:$5\|foo:bar`，`price foo` | `$5 bar`（key 没有分组，`$5` 按字面） |
| CR-08b | `([0-9]{3})[0-9]{4}:$1****`，`call 1234567 now` | `call 123**** now`（分组引用照常） |
| CR-09 | 替换后 86 字符，通道按 70 拆 | 先替换后拆分：2 段 |
| CR-10a/b | `foo:foofoo`，主通道 V807 失败改走 V808 | 主通道、备份通道都是 `foofoo` |

### 4.2 模板替换

| ID | 情况 | 预期 / 实测 |
|---|---|---|
| TP-01 / TP-02 | `your otp 1234` / `otp 12-34` | `your code is 1234 ok` |
| TP-03 | UCS2 `验证码 5678` | `验证码5678`，UCS2 |
| TP-04 | 模板只有 UNICODE，ASCII 消息 | `只有中文4321`，UCS2 |
| TP-05a/b | 模板 T2（带 `Sender: TPLSENDER`） | `sender tpl 1234`，发送方 TPLSENDER |
| TP-06 | T3 不存在，模板池 T3_a | `pool a 1234`，发送方 POOLSENDER |
| TP-07 | 规则 86（T86）、8613（T8613） | N13 → `T8613 1234`，N15 → `T86 1234` |
| TP-08 | 规则 86 有 T1、规则 8613 没有模板，发 N13 | 不替换：`otp 1234` |
| TP-09 | `IsReplaceTemplateBySender`，`Sender=SND1` | SND1 替换，SND2 不替换 |
| TP-10 | `SMSOptionTemplateCodeRegex` | `your code is AB1234 ok` |
| TP-11a/b | 主通道有模板，失败改走没有模板的备份 | 主通道替换；备份收到 `otp 2468` |
| TP-12 | 模板 T9 哪里都没有 | 不发，DR 10503 |

### 4.3 发送方长度控制（R830 → V802：Min 8、Max 11、Suffix 00）

| ID | 发送方 | 预期 / 实测 |
|---|---|---|
| OL-01 | `1234567` | `123456700` |
| OL-02 | `123456789012` | `12345678901` |
| OL-03 | `12345678` | 不变 |
| OL-05 | `ABC` | `ABC00` |
| OL-04 | 没配这个选项的通道 | 不变 |

### 4.4 发送方替换、前缀

| ID | 情况 | 预期 / 实测 |
|---|---|---|
| SR-01～04 | 客户侧（R840）：OLD1 → N13 / N15，OTHER → HK / N15 | NEW13、NEW1、ALLNEW、ALLNEW |
| SR-05 | 客户 R841 没开 `SMSOptionAdvancedSenderReplacement` | 不替换 |
| SR-06 | 通道侧（V803），R842 的 OLD3 | NEW3 |
| SR-06b | 通道侧没有这个发送方的规则 | 不变：OTHER |
| SR-06c | 通道侧 `Ossid=-1`，客户 R850 | NEW3X |
| PX-01 | V805：`AddOriPrefix4NewMT 00`、`RemoveRecPrefix4NewMT 86` | 发送方 `0012345`，接收号码 `15912345678` |
| LS-01 | 150 字符发往 V806（按 70 拆，通道侧 OLD6 → NEW6） | 3 段，每段发送方 NEW6 |

前缀退回和重新加载（R870，块 S870：86 的 OLD7 → NEW7，8613 的 OLD8 → NEW8；放在最后，因为要改写文件）：

| ID | 情况 | 预期 / 实测 |
|---|---|---|
| SR-07 | 8613…，OLD8 | 8613 的规则：NEW8 |
| SR-08 | 8613…，OLD7（只有 86 有这个发送方） | 退回 86：NEW7。2026-12-01 之前不替换（只再看 `all`），已修复 |
| SR-09 | 文件改成 86 的 OLD7 → NEW7B，`RELOAD_PHONE_PREFIX`（`senderReplacement -a`） | NEW7B |
| SR-10 | 8613 的规则被删掉 | OLD8 不替换 |
| SR-11 | 块 S840 被删掉 | R840 的 OLD1 不替换 |
| SR-12 | 删除文件后重新加载 | 保留在用的规则：NEW7B |
| SR-13 | 文件清空后重新加载 | 不替换 |

### 4.5 通道的随机发送方（`…Prefix4NewMT` 的号段随机）

V819 / V831：`SMSOptionReplaceOriPrefix4NewMT: 149118,855%4&62%4|2000,66%4&62%4`。发送方以 149118 开头时，从 8550000～8559999、620000～629999 里随机取一个（`855%4` 是 855 后随机 4 位，`&` 分隔号段）；以 2000 开头时，从 660000～669999、620000～629999 里取；`|` 分隔前缀。

| ID | 情况 | 预期 / 实测 |
|---|---|---|
| RP-01 | R854 发 12 条，发送方 `1491180…` | 都是 855xxxx 或 62xxxx（实测 620665、8550403 等） |
| RP-02 | 同上 | 每次重新取（12 条 12 个不同的号） |
| RP-03 | 发送方 `2000123` | 66xxxx 或 62xxxx（667865） |
| RP-04 | 发送方 `9999`（两个前缀都不是） | 不变 |
| RP-05 | 客户 R856 `SMSOptionReplaceOriPrefix4NewMO: all, 149118`，发送方 ABC | 入向换成 149118，再由通道随机：8559860 |
| RP-06 | RP-05 那条的供应商 DR | 客户收到的 DR 发送方是客户自己的 ABC |
| RP-07 | R855 发 150 字符的一条，V831 按 70 拆 | 3 段，同一个随机号（8557045） |
| RP-08 | R855 自己分 3 段发（各 60 字符），Core 合并成 180 字符后 V831 按 70 拆 | 3 段，同一个随机号（8550082） |

长短信各段相同，是因为 Core 先合并、再在拆分前做一次通道处理。整条消息改走备份通道或从 RMQ 整条重发时会重新取号（同一次发送的各段仍相同）；从 RMQ 重发单个分段时不再取号，保留原来的号。客户侧（`…Prefix4NewMO`）不要配随机号段：入向时每个分段各取一次，长短信按发送方合并会合并不上（客户侧不使用这种配置，没有改）。

### 4.6 已经拆好的分段从 RMQ 重发

V832：按 70 拆分、有重试码（2500）、随机发送方。第 2 段失败（2500）写进 RMQ，按 RMQ 的 SQL 还原这一段写进 MQM 流重发。重发的分段（`splitStatus > 0`）跳过内容替换、模板、通道模板和通道处理，按第一次发出的样子再发。

| ID | 情况 | 预期 / 实测 |
|---|---|---|
| PR-01a/b | R857（`foo:foofoo`）发 `foo` + 70 个 v + ` foo end`，发送方 149118 | 先替换再拆：2 段，`foofoo vvv…` 和 `vvvvvvv foofoo end`，同一个随机号（620045） |
| PR-01c/d | 第 2 段失败 | 写进 RMQ，MQM 重发 |
| PR-01e | 重发的第 2 段 | 内容还是 `vvvvvvv foofoo end`（不会再替换成 `foofoofoofoo`），发送方还是 620045 |
| PR-01f | — | 没有 DR |
| PR-02a/b | R858（模板 TL）发 `otp 1357` | 先套模板再拆：2 段，`your code is 1357, www…` 和 `www…`，验证码只在第 1 段 |
| PR-02c～e | 第 2 段失败，从 RMQ 重发 | 内容、发送方和第一次一样 |
| PR-02f | — | 没有 DR（不会因为第 2 段里没有验证码而模板失败回 10503） |

验证过这两组用例能发现问题：在测试服务器上临时让分段也重走替换，PR-01e、PR-02e 失败（重发的第 2 段内容变了，发送方被重新随机，如 622409 → 8558758），恢复后通过。

### 4.7 通道的名单

| ID | 情况 | 预期 / 实测 |
|---|---|---|
| LT-01 | 发送方 VBAD → V809（通道黑名单） | 不发，2111 |
| LT-02 | 接收号码 `8613899999999` → V809 | 不发，2121 |
| LT-03 | 内容含 `vendorbad` → V809 | 不发，2201 |
| LT-04 | 都不命中 → V809 | 发出 |
| LT-05 | V816 有白名单，发送方 OTHER | 不发，2112 |
| LT-06 | 发送方 VGOOD（在白名单里） | 发出 |
| LT-07 | V815 是 VIP，发送方 VBAD 在它的黑名单里 | 不查发送方名单，发出 |

### 4.8 改道、重发、DR

| ID | 情况 | 预期 / 实测 |
|---|---|---|
| RB-01 | R849 → 主通道 V817（AddOri 11） | `11S` |
| RB-02 | 失败改走备份 V818（AddOri 22） | `22S`（不是 `2211S`） |
| RB-03 | R851 → V817，内容 `foo` | `11S`，`foofoo` |
| RB-04 | 失败写 RMQ，MQM 重发 | 还是 `11S`、`foofoo`（不是 `1111S`、`foofoofoofoo`） |
| DR-01 | R850 的 OLD3 → V803 发出为 NEW3X；供应商 DR DELIVERED | 客户收到的 DR 发送方：客户自己的 OLD3，再加 `AddOriPrefix4DRMO 99`：`99OLD3` |

### 4.9 通道的 Foreword

通道配 `Foreword: 文字`：Core 发给这个通道前把文字加在内容前面（模板、签名、编码转换之后，拆分之前；带 UDH 的不加）。

| 编号 | 配置 | 情况 | 预期 / 实测 |
|---|---|---|---|
| FW-01 | V833 `Foreword: MKTPT:2034:`；R862 主 V833、备份 V834 | 发 `abc` | `MKTPT:2034:abc` |
| FW-02 | V834 `Foreword: FW2:` | V833 失败，改走 V834 | `FW2:abc` |
| FW-03 | R863 只有主 V833 | V833 失败，从 RMQ 重发回 V833 | `MKTPT:2034:abc`（只加一次） |
| FW-04 | V835 `Foreword: MKTPT:2034:`，按 70 拆分；R864 | 150 字 | 整条前加一次再拆成 3 段，只有第 1 段以 Foreword 开头 |

FW-02、FW-03 在修复前失败，收到的都是 `abc`：加过 Foreword 的标志随消息存进 Redis、从不清除，`eedcc6c` 起每次进 Core 恢复客户原文后就不再加。2026-12-01 修复：`startFromCustomerText` 恢复原文时清掉这个标志（内容签名的标志一起清；签名目前不使用，没有用例）。

### 4.10 通道侧模板（vendorTemplateReplacement.cfg）

R868、R869 → V839。文件：

```
[VT839]
CCBSSID: 839
ContentReplacement: (PhonePrefix=86,TemplateId=T1,SenderAddress=all,Ossid=-1,Rssid=839);(PhonePrefix=8613,TemplateId=T86,SenderAddress=SNDX,Ossid=-1,Rssid=839);(PhonePrefix=852,TemplateId=T2,SenderAddress=all,Ossid=868,Rssid=839)
```

| 编号 | 情况 | 预期 / 实测 |
|---|---|---|
| VT-01 | R869 → 8615…，`otp 1234` | T1：`your code is 1234 ok` |
| VT-02 | 8613…，发送方 SNDX | 8613 的规则，T86：`T86 1234` |
| VT-03 | 8613…，发送方 OTHER | 8613 的规则发送方对不上，退回 86 的规则：T1 |
| VT-04 | R868 → 852 | `Ossid=868` 的规则：T2，发送方换成模板的 TPLSENDER |
| VT-05 | R869 → 852 | 852 的规则只给 868：不替换 |
| VT-06 | 内容 `hello`（没有验证码） | 不发出，DR 10503 |
| VT-07 | 文件改成只有 86→T2，发 `RELOAD_VENDOR_REPLACE`（即 `vendorContentRP -a`） | T2：`sender tpl 1234` |
| VT-08 | 8613…，发送方 SNDX | 8613 的规则已删除：按 86，T2 |
| VT-10 | 删除文件后重新加载 | 读不了，保留在用的规则：T2 |
| VT-09 | 文件清空后重新加载 | 不再替换：`otp 1234` |

VT-03、VT-09 在修复前失败：较长前缀命中后只再看 `all`，不退回较短前缀；文件清空后重新加载，旧规则一直用到重启。2026-12-01 修复。

### 4.11 排除客户、排除发送方（`ExcludeOssid`、`ExcludeSenderAddress`）

配置和每条用例的预期见《发送方替换排除客户设计》第 7 节，这里列结果（2026-12-01，全部通过）：

| 分组 | 用例 | 内容 |
|---|---|---|
| 发送方替换，通道侧（V843，块 S843 的 13 条规则） | SR-14～26 | 排除客户后退到 all、客户自己的规则优先、排除发送方后用下一条、较长前缀优先、完全相同的规则用前一条、发送方重叠按写的顺序、写错位置的排除字段被忽略、`Ossid` 写名称的规则丢弃、排除名单里不是数字的项丢弃 |
| 加载时的 WARN | SR-21w、23w～26w | 各条在 Core 日志里有 WARN，带块名和规则原文 |
| 发送方替换，客户侧（R874，块 S874） | SR-27～29 | 排除发送方；客户侧的块里 `ExcludeOssid` 被忽略（WARN） |
| 通道侧模板（V844，块 VT844） | VT-11～15 | 同样的规则：排除客户、排除发送方、完全相同的规则、`Ossid` 写名称 |
| 重新加载 | SR-30、VT-16 | 改了排除名单后 `senderReplacement -a` / `vendorContentRP -a` 生效 |

## 5. 第一版的结果（修复前）

2026-11-27 上午第一版（31 项通过、13 项失败）的失败项和原因：

| 用例 | 原因 | 修复 |
|---|---|---|
| OL-01、OL-02 | 长度控制在流模式下没人调用 | 恢复（`ChannelOutboundPreparer`） |
| SR-06 | 通道侧 `SenderReplacement` 没人调用 | 恢复 |
| SR-07、SR-08 | `A2PSenderAddrReplace` / `A2PRecipientAddrReplace` 没人调用 | 不再支持，用例去掉 |
| CR-02c | 号码占位符按忽略大小写判断 | 要完全相同且含 `@phone#` |
| CR-04b | 前缀组、组内规则在 HashMap 里，先后不定 | 规定顺序 |
| CR-08 | `$5` 被当分组引用，异常后整个客户的替换都放弃 | 只有 key 有这个分组才算引用；一条出错只跳过这一条 |
| CR-10b | 改道时内容再替换一次 | 每次从客户原文算 |
| TP-05b | 模板 ID 正好存在时不读 Sender | 都读 |
| TP-08 | 按前缀选模板，不看路由的规则 | 按路由的规则选 |

## 6. 最近一次结果

| 时间 | 环境 | 结果 |
|---|---|---|
| 2026-11-27 | 测试服务器全量回归（`eedcc6c`） | ReplacementIT 56 项全部通过；全量 2445 项通过、0 失败、26 项已知缺陷 |
| 2026-11-27 | 测试服务器，加了随机发送方用例后单独运行 | 64 项全部通过 |
| 2026-11-27 | 测试服务器，加了分段从 RMQ 重发的用例后单独运行 | 76 项全部通过 |
| 2026-12-01 | 测试服务器，加了 Foreword 用例（4.9）并修复后单独运行 | 80 项全部通过；不带修复时 FW-02、FW-03 失败 |
| 2026-12-01 | 测试服务器，加了通道侧模板用例（4.10）并修复后单独运行 | 90 项全部通过；修复前 VT-03、VT-09 失败 |
| 2026-12-01 | 测试服务器，加了 SR-07～13 并修复后单独运行 | 97 项全部通过；修复前 SR-08 失败 |
| 2026-12-01 | 测试服务器，实现排除客户、排除发送方后单独运行（4.11） | 126 项全部通过 |

## 7. 没有覆盖到的

| 内容 | 说明 |
|---|---|
| HTTP 通道 | 通道处理对 HTTP 通道同样执行，没有单独的用例 |
| 从数据库读回 `InSenderAddr` | 不连数据库；测试服务器 MySQL 加列后可用 WdqExpiryIT 那样的手动套件验证 |
| 模板的 `$srdm$` 随机码 | 没有用例 |
| 通道名单 NonPA + 65 只查 `-2` | 没有用例 |
