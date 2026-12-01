# 发送方替换支持 sender 池设计

> 日期：2026-12-01。状态：**已实现**（`SenderPool`、`A2PCustomerManager.ReplaceRule` / `doSenderAddressReplace`）。第 8 节问题 1～3 已确认，问题 4 已说明（2026-12-01）。测试：`ReplacementIT` SP 组（《替换功能测试（ReplacementIT）》4.13），测试服务器上全部通过。
>
> 需求：现在要用 sender 池，只能在通道账号（cm.cfg）上配；希望在 `senderReplacement.cfg` 的替换规则里直接配一个 sender 池，命中规则时从池里选一个作为新的发送方。

## 1. 现状

### 1.1 通道账号上的 sender 池

通道的 `SMSOptionReplaceOriPrefix4NewMT`（`ReplacePrefix`）可以写号段随机：

```text
SMSOptionReplaceOriPrefix4NewMT: 149118,855%4&62%4|2000,66%4&62%4
```

- 发送方以 `149118` 开头时，在 `855%4`（855 后随机 4 位，即 8550000～8559999）、`62%4` 里随机取一个；`|` 分隔前缀，`&` 分隔号段；号段也可以写 `1586666-1586669%4`。
- 限制：
  - 只能是**随机数字号段**，不能是一组字母发送方（如 `BANKA`、`BANKB`）；
  - 只按**原发送方前缀**选，不能按接收号码国家、发送方、客户来区分；
  - 配在通道上，所有走这个通道的客户都一样，要区分客户只能开多个通道账号。

### 1.2 senderReplacement.cfg

```text
[S843]
CCBSSID: 843
SenderReplacement: (PhonePrefix=86,ReplaceTo=NEW1,SenderAddress=OLD1|OLD2,Ossid=-1,Rssid=843,ExcludeOssid=871)
```

- 按接收号码前缀（最长优先，最后 `all`）、客户（`Ossid`，先本客户再 `-1`）、原发送方（`SenderAddress`，列出的先于 `all`）、排除条件选出**一条规则**，发送方换成它的 `ReplaceTo`。规则和选法见《发送方替换排除客户设计》。
- 在两个地方做：
  - 客户侧：客户开了 `SMSOptionAdvancedSenderReplacement`，`CoreMessageProcessor` 入向时按**客户 ssid 的块**替换；
  - 通道侧：通道开了 `SMSOptionAdvancedSenderReplacement`，`ChannelOutboundPreparer` 发往通道前按**通道 ssid 的块**替换，之后才做通道的 `…Prefix4NewMT`。
- `ReplaceTo` 现在只能是一个值。

## 2. 方案：ReplaceTo 写成池

`ReplaceTo` 可以写多个，`|` 分隔（和 `SenderAddress` 的多个值写法相同）：

```text
SenderReplacement: (PhonePrefix=62,ReplaceTo=BANKA|BANKB|BANKC,SenderAddress=all,Ossid=-1,Rssid=843)
SenderReplacement: (PhonePrefix=86,ReplaceTo=BANKA:70|BANKB:30,SenderAddress=OTP,Ossid=8801,Rssid=843)
SenderReplacement: (PhonePrefix=855,ReplaceTo=855%4|62%4,SenderAddress=all,Ossid=-1,Rssid=843)
SenderReplacement: (PhonePrefix=91,ReplaceTo=VMBANK|VMPAYS,SenderAddress=all,Ossid=-1,Rssid=843,PoolMode=recipient)
```

| 写法 | 含义 |
|---|---|
| `ReplaceTo=NEW1` | 和现在一样，一个值 |
| `ReplaceTo=A\|B\|C` | 池：每次从 A、B、C 里选一个，机会相等 |
| `ReplaceTo=A:70\|B:30` | 按权重选（70% / 30%）；没写权重的项当 1 |
| `ReplaceTo=855%4\|62%4` | 号段项：和通道 `…Prefix4NewMT` 的号段写法相同，`855%4` 是 855 后随机 4 位，`1586666-1586669%4` 是这几个前缀后随机 4 位；可以和普通发送方混写 |
| `PoolMode=random`（默认） | 每条 MT 随机选 |
| `PoolMode=recipient` | 按接收号码固定：同一个接收号码总是选到同一个（池不变时），适合要求“同一用户收到的发送方固定”的场景 |

- 规则的选法（前缀、客户、原发送方、排除条件）完全不变，池只影响“命中这条规则后换成什么”。
- 客户侧、通道侧都支持（同一个文件，同一段代码）。

## 3. 选择方法

| 情况 | 选法 |
|---|---|
| `PoolMode=random`，单条短信 | 随机（按权重） |
| `PoolMode=random`，**客户侧**、客户自己分段发的长短信（每段是一条 MT，各自经过入向） | 每段各自随机（2026-12-01 确认不做按长短信参考号哈希）：各段发送方可能不同，Core 按发送方合并长短信会合不上（和通道随机号段配在客户侧的问题相同，《替换功能测试》4.5）。**客户会分段发长短信时，客户侧的池用 `PoolMode=recipient`**：各段接收号码相同，选到的发送方相同 |
| `PoolMode=random`，**通道侧** | 随机即可：通道侧在 Core 合并后、拆分前对整条做一次，各段本来就相同 |
| `PoolMode=recipient` | 用“接收号码”算哈希选：同一个号码总是同一个，长短信各段自然相同 |
| 号段项被选中 | 再在号段里随机生成号码（`recipient` 模式下用接收号码的哈希生成，同一号码得到同一个号） |

按权重的哈希选择：把哈希值对权重总和取模，落在哪个区间就选哪个，分布和随机一样按权重。

## 4. 改道、重发、DR、MO

| 情况 | 结果 |
|---|---|
| 改走备份通道、从 DB 整条重发 | 通道侧从 `InSenderAddr`（进通道处理前的发送方）重新做，`random` 模式会重新选（和通道随机号段一样）；`recipient` 模式选到的不变 |
| 从 RMQ 重发单个分段 | 不再做通道处理，保留第一次发出的发送方（现有逻辑） |
| 给客户的 DR | 发送方还原成客户原来的（`OriginalSenderAddr`），和现在替换一个值时相同 |
| MO 回复到池里的发送方 | 不处理，和现在替换成一个值时一样（池里各发送方的 MO 由通道 / 客户配置决定） |

## 5. 加载检查（RELOAD_PHONE_PREFIX）

| 写法 | 结果 |
|---|---|
| 池里有空项（`A\|\|B`）、重复项 | 去掉空项、重复项，WARN |
| 权重不是正整数（`A:0`、`A:x`） | 这一项不要，WARN；全部不要了时整条规则不用，WARN |
| 只写一个值（没有 `\|`、不是号段、没写 `PoolMode`） | 原样当发送方，和现在完全一样（哪怕里面有 `:`，如 `ReplaceTo=A:0` 就换成 `A:0`），不按池解析，已有配置的行为不变 |
| 号段项写错（`855%x`、`9-1%4`、随机位数 > 15） | 这一项不要，WARN |
| `PoolMode` 不是 `random` / `recipient` | 按 `random`，WARN |
| 一个值、没有权重 | 和现在完全一样 |

日志：选中时 DEBUG `[SENDER-POOL] {规则} picked BANKB (2 of 3, random)`；MT 发送方变化仍由现有的 `[MT-CHANNEL] ... sender X -> Y` 记录。

## 6. 改动

1. `A2PCustomerManager.ReplaceRule`：`value` 之外加 `SenderPool pool`（只给 `SenderReplacement` 用；`vendorTemplateReplacement.cfg` 的 `TemplateId` 不变）。`parseReplaceRules` 解析 `ReplaceTo` 的多值、权重、号段项和 `PoolMode`，做第 5 节的检查。
2. 新类 `SenderPool`（`com.king.gmms.domain`）：`pick(GmmsMessage msg)` 按第 3 节选（问题 3 不做，客户侧、通道侧选法相同，不用区分）；号段项的写法和展开规则和 `ReplacePrefix` 相同（为不影响通道现有配置，`ReplacePrefix` 没有改，`SenderPool.range` 按同样规则实现）。`recipient` 模式用接收号码的 64 位哈希选，同一号码在各模块、重启后都一样。
3. `doSenderAddressReplace(ssid, msg)`：`msg.setSenderAddress(r.pool == null ? r.value : r.pool.pick(msg))`，调用方不变。
4. 《配置项说明》`senderReplacement.cfg` 一节补充池的写法；`config:file:phonePrefix`（Redis 里的生效内容）不用改，写的是各块的配置值（池按原样出现在 `ReplaceTo` 里）。

## 7. 测试用例（`ReplacementIT`，senderReplacement 的 SR 组后面加 SP 组）

| # | 配置 | 预期 |
|---|---|---|
| SP-01 | `ReplaceTo=NEW1`（一个值） | 和现在一样：NEW1 |
| SP-02 | `ReplaceTo=A\|B\|C`，发 300 条 | 只出现 A、B、C，各约 1/3（每个都在 60～140 之间） |
| SP-03 | `ReplaceTo=A:90\|B:10`，发 300 条 | A 约 270，B 约 30（A 在 230～300 之间） |
| SP-04 | `ReplaceTo=855%4\|BANKA` | 要么 BANKA，要么 855 开头的 7 位数字 |
| SP-05 | `PoolMode=recipient`，同一号码发 20 条、另两个号码各发 20 条 | 每个号码 20 条发送方相同 |
| SP-06 | 客户侧（客户开 `SMSOptionAdvancedSenderReplacement`），客户自己分 3 段发长短信，`recipient` | 3 段发送方相同，Core 合并成一条 |
| SP-06b | 同上，`random` | 记录现状：各段各自随机，可能合并不上（文档说明，配置时用 recipient） |
| SP-07 | 通道侧，150 字符长短信、通道按 70 拆，`random` | 3 段发送方相同 |
| SP-08 | 通道侧，改走备份通道 | 备份通道按自己的块重新替换（`random` 可能不同）；`recipient` 相同 |
| SP-09 | 从 RMQ 重发第 2 段 | 发送方和第一次发出的相同 |
| SP-10 | 池命中后给客户的 DR | 发送方是客户原来的 |
| SP-11 | `ReplaceTo=A:0\|B`；`A\|\|A\|B`；`855%x\|B` | 去掉错误项、空项、重复项，WARN；只剩 B |
| SP-12 | `ReplaceTo=A:0\|B:0` | 一项都不剩：整条规则不用，WARN；按其他规则或不替换 |
| SP-13 | `PoolMode=abc` | 按 random，WARN |
| SP-14 | 池规则 + `ExcludeOssid`、`ExcludeSenderAddress` | 排除照常，被排除的不换 |
| SP-15 | 改文件后 `RELOAD_PHONE_PREFIX` | 新池生效 |

## 8. 待确认

| # | 问题 | 建议 |
|---|---|---|
| 1 | 池里要支持哪几种：一组发送方、权重、号段随机（和通道一样的 `855%4`） | **已确认**：三种都支持 |
| 2 | 选法：每条随机（默认），要不要再提供“按接收号码固定”（`PoolMode=recipient`） | **已确认**：提供 |
| 3 | 客户侧客户自己分段发的长短信：按“客户 + 原发送方 + 接收号码 + 长短信参考号”的哈希选，保证各段相同 | **已确认不做**：`random` 下各段各自随机；客户会分段发长短信时，客户侧的池配 `PoolMode=recipient`（第 3 节） |
| 4 | 改走备份通道时，`random` 模式重新选，还是沿用第一次选到的 | 按设计重新选（备份通道按自己的块再做一次替换）。`random` 每做一次替换就重新随机，所以改道后用户看到的发送方可能变；`recipient` 按接收号码算，不随机，只要备份通道规则的池和主通道相同，改道前后选到的是同一个。要求同一用户收到的发送方始终不变（包括重试、改道）时配 `recipient`，不用另外记住第一次选了谁 |
