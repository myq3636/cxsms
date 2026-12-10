# 假 DR 按号码前缀排除设计

> 日期：2026-12-10。状态：**已实现**（第 7 节），三项一起做。
> 需求：客户配置 `SMSOptionSendFakeDRByInSubmitRecPrefixInCU`（假 DR 方式 1，按接收号码前缀）支持“非”。例如：除了 852、84 开头的号码，其他号码都回假 DR。这样只需写少数几个要排除的前缀，不用把要回假 DR 的国家全部列出来。
> 同样的写法也用在通道的 `SMSOptionRecPrefixForFakeDR`（方式 2）和客户的 `SMSOptionDRSuccessRatioPrefix`（方式 3）上（第 6 节第 3 点）。

## 1. 现状

| 项 | 现在的做法 |
| --- | --- |
| 配置 | 客户块（`cm.cfg`）里的 `SMSOptionSendFakeDRByInSubmitRecPrefixInCU`，接收号码前缀，逗号分隔，例如 `8613,852` |
| 解析 | `A2PCustomerInfo` 按逗号拆成列表（`smsSendFakeDRByInSubmitRecPrefixInCU`）。每一项不去空白：写成 `86, 852` 时，` 852` 永远匹配不上 |
| 判断 | `isFakeDrByInSubmit(recipient)` = `SMSOptionSendDRByInSubmitInCU` **或** 接收号码以列表中某一项开头（`startsWith`） |
| 用到的地方 | 只有一处：`FakeDr.onRouted`（方式 1，消息路由成功、交给 Client 之前）。决定回假 DR 后，消息带上 `GIVEN_BIT`，之后的真实 DR、失败 DR 只记 CDR。没有决定回的，走正常的 DR 流程（《假DR逻辑重新设计》第 5 节） |
| 生效 | `RELOAD_CUSTOMER` |
| Portal | 不读、不改这项 |

要表达“除了 852、84 都回”，现在只能把其余国家的前缀全部列出来。

## 2. 方案

### 2.1 两个做法

| 做法 | 写法 | 优点 | 缺点 |
| --- | --- | --- | --- |
| **A（建议）**：同一项里用 `!` 表示排除 | `SMSOptionSendFakeDRByInSubmitRecPrefixInCU: !852,!84` | 一项就能表达“包含”“排除”和两者混合；和需求说的“这个配置项支持非”一致；读起来直观 | 旧版本的网关不认识 `!`，把 `!852` 当成一个普通前缀（见第 5 节，升级顺序要注意） |
| B：另加一项排除列表 | `SMSOptionSendDRByInSubmitInCU: true` 加 `SMSOptionSendFakeDRByInSubmitRecPrefixExcludeInCU: 852,84` | 旧版本不认识新配置项时只是忽略 | 一个意思要配两项；“包含”和“排除”分在两处，混合写法时容易看错优先级 |

建议用 **A**。

### 2.2 写法（做法 A）

- 逗号分隔，每一项**前后空白去掉**（顺带修掉第 1 节说的空白问题），空项忽略。
- 不带 `!` 的项是**包含**；`!` 开头的项是**排除**，`!` 后面是前缀。
- 只有一个 `!`、`!` 后面是空的项：忽略，加载时记一条 WARN。
- 同一个前缀既写了包含又写了排除（如 `852,!852`）：按排除处理，加载时记 WARN。

### 2.3 判断规则

记接收号码为 `r`，列表里所有能匹配 `r` 的项中**最长的那一项**为 `m`（最具体的优先，和路由的前缀匹配一样）：

1. 有 `m`：`m` 是包含 → 回假 DR；`m` 是排除 → **不回**。
2. 没有 `m`：
   - `SMSOptionSendDRByInSubmitInCU=true` → 回；
   - 列表里**只有排除项**（没有一个包含项）→ 回（只写排除，就表示“其他都回”）；
   - 其他情况 → 不回。

要点：

- **排除优先于 `SMSOptionSendDRByInSubmitInCU`**：`SMSOptionSendDRByInSubmitInCU=true` 加 `!852,!84` 时，852、84 不回，其他都回。原来是“或”的关系，`true` 时前缀列表不起作用；现在排除项总是起作用。
- **没有 `!` 的配置，结果和原来完全一样**：只有包含项时，规则 1、2 就是原来的“`InCU` 或匹配某个前缀”。
- 判断的位置不变（只在 `FakeDr.onRouted`），只是 `isFakeDrByInSubmit` 的结果变了；不回假 DR 的号码照原样走真实 DR、失败 DR。

### 2.4 例子

| 配置 | 852… | 84… | 86… | 8613… | 1… |
| --- | --- | --- | --- | --- | --- |
| （不配） | 不回 | 不回 | 不回 | 不回 | 不回 |
| `8613,852`（原来的写法） | 回 | 不回 | 不回 | 回 | 不回 |
| **`!852,!84`**（这次的需求） | **不回** | **不回** | 回 | 回 | 回 |
| `SMSOptionSendDRByInSubmitInCU: true` + `!852,!84` | 不回 | 不回 | 回 | 回 | 回 |
| `86,!8613`（86 回，但 8613 不回） | 不回 | 不回 | 回 | **不回** | 不回 |
| `SMSOptionSendDRByInSubmitInCU: true` + `!86,8613`（其他都回，86 只有 8613 回） | 回 | 回 | 不回 | **回** | 回 |
| `!86,8613,852` | 回 | 不回 | 不回 | 回 | 不回 |

最后一行：列表里有包含项（8613、852），所以没有命中任何项的号码（84、1）按原来的规则“不回”。只写排除项时才表示“其他都回”；混合写法又想“其他都回”，要加 `SMSOptionSendDRByInSubmitInCU: true`（倒数第二行）。见第 6 节第 1 点。

## 3. 实现

| 位置 | 改动 |
| --- | --- |
| 新增 `com.king.gmms.domain.RecipientPrefixRule` | 不可变的小类。`parse(String)`：按逗号拆分、去空白，分成包含、排除两组，记下加载时的提示（只有 `!`、同一个前缀既包含又排除）。所有项按长度从长到短排好，`match(recipient)` 顺序找到的第一项就是最长的匹配项，返回包含 / 排除 / 没有匹配。`decide(recipient, everyone)`：方式 1 的规则（2.3）；`allows(recipient)`：方式 2、3 的规则（空 = 全部，否则同 `decide(recipient, false)`） |
| `A2PCustomerInfo` 加载 | 三项都用 `RecipientPrefixRule.parse`，分别存到 `fakeDrInSubmitRule`、`fakeDrOutSubmitRule`、`drSuccessRatioRule`。原来的三个列表（`smsSendFakeDRByInSubmitRecPrefixInCU`、`smsRecPrefixForFakeDR`、`drSuccessRatioPrefix`）和 getter、setter 保留，只放包含项；setter 同时重建规则。原来两段手写的拆分（不去空白）和 `prefixList` 去掉 |
| `A2PCustomerInfo` 判断 | `isFakeDrByInSubmit`（方式 1，`FakeDr.onRouted`）= `fakeDrInSubmitRule.decide(recipient, SMSOptionSendDRByInSubmitInCU)`；`isNeedFakeDRForRecPrefix`（方式 2，`isFakeDrByOutSubmit`）、`isDrSuccessRatioRecipient`（方式 3）= `allows`；`isNeedFakeDRByInSubmitRecPrefixInCU`、`isNullFakeDRByInSubmitRecPrefixInCU` 改为按规则（没有其他调用方） |
| 加载日志 | 配了排除项：INFO `客户: 配置项: include=[…], exclude=[…]`；只有 `!`、同一前缀既包含又排除：WARN |
| `FakeDr` | 不改 |
| 配置说明 | `docs/配置项说明.md` 5.9 三项的说明、假 DR 配置示例、配置变化记录 |

### 3.1 改动大小

| 文件 | 改动 |
| --- | --- |
| `RecipientPrefixRule.java`（新） | 约 130 行 |
| `A2PCustomerInfo.java` | 加 33 行、删 74 行（原来重复的拆分和匹配代码换成调用规则类） |
| 测试 | 单元测试 `RecipientPrefixRuleCheck`（20 项，新）；`FakeDrIT` 加 12 项（FN-15a～l） |

调用方（`FakeDr`、Core 的其他代码）不用改；没有新增配置项、GmmsConfig 项，不涉及热加载白名单。

### 3.2 性能

- 每条 MT 的判断：方式 1 在路由成功时判断一次，方式 2 在外发成功时一次，方式 3 在收到不是 DELIVERED 的真实 DR 时一次。原来是遍历前缀列表做 `startsWith`，现在是遍历预先按长度排好的数组做 `startsWith`，找到第一项就返回。**不多一次 Redis、数据库、网络操作，不创建对象。**
- 实测（本机 JDK 17，5 千万次，号码随机）：

  | 写法 | 原来 | 现在 |
  | --- | --- | --- |
  | 5 个前缀 `8613,852,84,62,91` | 约 34 ns/次 | 约 30 ns/次 |
  | `!852,!84` | — | 约 19 ns/次 |

  原来的列表要遍历完才知道“不匹配”，现在一样；排序带来的差别在误差范围内。相对一条消息的处理（毫秒级），可以忽略。
- 解析只在加载客户（启动、`RELOAD_CUSTOMER`）时做一次。

## 4. 测试

| # | 用例 | 预期 | 在哪 |
| --- | --- | --- | --- |
| U1 | 2.4 表格里的每一行，加上不开 `SMSOptionSendDRByInSubmitInCU` 的 `!86,8613` | 和表格一致 | `RecipientPrefixRuleCheck` RP-01～09 |
| U2 | 空白、空项、只有 `!`、`! 852`、`852,!852`、号码为空 | 去空白后匹配；空项、只有 `!` 忽略并有提示；`852,!852` 按排除并有提示；号码为空不匹配任何项 | RP-10～14 |
| U3 | 方式 2、3 的“空 = 全部”：不配、`8613,84`、`!852`、`86,!8613` | 不配全部；其余按规则 | RP-15～18 |
| U4 | 写的顺序不影响：`!8613,86`、`86,!8613`、`!86,861380` | 最长的一项决定 | RP-19 |
| U5 | 没有 `!` 的老配置：随机 2000 组前缀列表和号码，和原来的代码逐个比对（方式 1 和方式 2、3 两种规则） | 0 处不同 | RP-20 |
| I1 | 客户 `!852, !84`（带空格），通道带可重试错误码：852 的 MT | 路由时不回假 DR；重试到最后一次失败，收到失败 DR | `FakeDrIT` FN-15a、b |
| I2 | 同一客户 86 的 MT | 路由后马上收到 DELIVERED | FN-15c |
| I3 | 客户 `SMSOptionSendDRByInSubmitInCU: true` + `!852` | 852 路由时不回，之后收到通道的真实 DR；86 路由时回 | FN-15d～f |
| I4 | 通道 `SMSOptionSendDRByOutSubmit: true` + `SMSOptionRecPrefixForFakeDR: !852` | 86 外发成功后回假 DR；852 不回，收到通道的真实 DR | FN-15g～i |
| I5 | 客户 `SMSOptionDRSuccessRatio: 100` + `SMSOptionDRSuccessRatioPrefix: !852`，通道回 UNDELIV | 86 改成 DELIVERED；852 保留 UNDELIV | FN-15j、k |
| I6 | 加载日志 | 有 `include=[], exclude=[852, 84]` 的 INFO | FN-15l |
| R | 全量回归 | 全部通过 | 第 7 节 |

`RELOAD_CUSTOMER` 走的是同一个加载方法（重新解析三项），没有单独测。

## 5. 兼容和升级

- 没有 `!` 的配置：行为不变。
- **旧版本网关读到带 `!` 的配置**：把 `!852` 当成一个普通前缀，永远匹配不上。只写排除项（`!852,!84`）时，旧版本**一条都不回假 DR**，和想要的正好相反。所以：
  - **先把所有网关升级到支持 `!` 的版本，再在 `cm.cfg` 里用 `!`**；
  - 两台测试机是两套独立的网关，各自升级、各自改配置。
- 回退到旧版本前，先把配置里的 `!` 项去掉（或改回列出包含的国家）。

## 6. 确认的决定（2026-12-10）

| # | 问题 | 决定 |
| --- | --- | --- |
| 1 | 混合写法（既有包含又有排除）时，没有命中任何项的号码回不回？ | 按 2.3：有包含项就“不回”，只有排除项才“都回”；要“其他都回”时配 `SMSOptionSendDRByInSubmitInCU: true`。老配置的含义不变 |
| 2 | 排除项要不要也压过 `SMSOptionSendDRByInSubmitInCU: true`？ | 要：`true` + `!852` 是“除了 852 都回”的另一种写法 |
| 3 | 同类的另外两项要不要一起支持 `!`：通道的 `SMSOptionRecPrefixForFakeDR`（方式 2）、客户的 `SMSOptionDRSuccessRatioPrefix`（方式 3） | 一起做，同一个 `RecipientPrefixRule`。这两项“空就是全部”：`!852` = 除了 852 都按方式 2 / 方式 3；混写时没命中的号码不按方式 2 / 3 处理 |
| 4 | 前缀要不要按“国家码”而不是任意数字前缀？ | 不改：按号码前缀（`startsWith`），可以写到运营商号段（如 8613） |

## 7. 实现和测试结果（2026-12-10）

- 代码：第 3 节。
- 单元测试 `RecipientPrefixRuleCheck`（`suites.txt`，`unit`）：20 项全部通过，包括老配置和原来的代码 2000 组比对 0 处不同。
- 在测试机 A 上（JDK 17，回归自带的 Redis 16379，不碰 A 上运行的网关）：`RecipientPrefixRuleCheck` 20、`CoreDrBizIT` 41、`FakeDrIT` 39（新增 12 项）全部通过。
- 全量回归（A，104 个套件）：通过 2832、失败 1、已知 25、FIXED 1。失败的是 `GwMetricsAgent`：回归代码只拷了 `src`、`jar`、`regression`，没有拷 `tools/gw-metrics-agent` 的 Maven 工程，没有测试报告，和这次改动无关。FIXED 是 `ServerFuncIT` 的 P-02（bind 之前的 enquire_link，`known-defects.txt` 里记为时序竞争、有时会通过），也和这次改动无关。
- 2026-12-10 晚 A、B 两台的网关换成 `beaf9f3`（《两台机器全新部署手册》第 16 节）。
