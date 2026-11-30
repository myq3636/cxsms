# 消息统计测试（StatisticCountIT）

> 日期：2026-11-30。用例代码：`regression/test/it/StatisticCountIT.java`，套件 `StatisticCountIT`（`regression/suites.txt`，it 模式）。
> 测的是账号级别的消息统计 `NeedStatisticMsgCount` / `NeedStatisticMsgCountByCountry`。

## 1. 结论

11 条全部通过：功能生效。客户账号统计 IN_SUBMIT，通道账号统计 OUT_SUBMIT 和 OUT DR，分全部和按国家两种。

## 2. 功能

写 CDR 时（`CDRManager.incStat`），对开了选项的账号在 state Redis 的 hash `StMsgCount` 里加 1：

| 字段 | 什么时候加 | 账号 |
|---|---|---|
| `IN:{ossid}` / `IN:{ossid}:{地区码}` | IN_SUBMIT CDR | 客户 |
| `OUT:{rssid}` / `OUT:{rssid}:{地区码}` | OUT_SUBMIT CDR，状态 2500 的不算 | 通道 |
| `OUTDR:{rssid}` / `OUTDR:{rssid}:{地区码}` | OUT_DELI_REP CDR | 通道 |

- `NeedStatisticMsgCount` 加全部的字段，`NeedStatisticMsgCountByCountry` 加按国家的字段（地区码按接收号码，如 CN、HK）。
- 长短信：客户提交一次算 1 条 IN，发给通道的每段各算 1 条 OUT。
- 读取和清零由 `StatisticMsgCountHttpServlet` / `StatisticCountryMsgCountHttpServlet` 提供；测试服务器的 web.xml 里没有注册，没有测。

## 3. 配置

| 账号 | 选项 |
|---|---|
| R960、R964、R966 | 两个都开 |
| R967 | 只开 `NeedStatisticMsgCount` |
| R963 | 不开 |
| V961 | 两个都开，`SMSOptionSubmitRetryCode: 2600` |
| V965 | 两个都开，按 70 字拆分 |
| V962 | 不开 |

## 4. 用例

| 编号 | 情况 | 预期 |
|---|---|---|
| ST-01 | R960 → V961 发往 86，通道接受 | `IN:960`=1，`IN:960:CN`=1 |
| ST-02 | 同上 | `OUT:961`=1，`OUT:961:CN`=1 |
| ST-03 | 通道回 DR | `OUTDR:961`=1，`OUTDR:961:CN`=1 |
| ST-04 | — | 客户没有 OUT，通道没有 IN |
| ST-05 | 发往 852 | 全部 2，HK 1，CN 仍是 1 |
| ST-06 | 客户不开、通道开 | 只有 OUT |
| ST-07 | 客户开、通道不开 | 只有 IN |
| ST-08 | 只开 `NeedStatisticMsgCount` | 只有全部，没有按国家 |
| ST-09 | 发送失败 2500 | IN 加，OUT 不加 |
| ST-10 | 发送失败，其他错误码 | OUT 加 |
| ST-11 | 150 字的长短信拆成 3 段 | IN 1，OUT 3，按国家 OUT 3 |
