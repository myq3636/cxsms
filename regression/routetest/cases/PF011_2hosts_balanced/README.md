# PF011 两台机器、两个 Server 均衡

流量、客户、通道和 `PF010_2hosts_step` 一样（5 个营销客户各 16%、5 个 OTP 客户各 4%；每个客户 6 个 bind；通道 RTVM1、RTVO1 各 6 个 bind，两个 Client 各 3 个：`SessionNumber=6`，它是所有 Client 加起来的个数，按 Client 个数平分、除不尽向上取整；PF010 写的 3 实际是每个 Client 2 个，共 4 个）。区别：

| 项 | PF010 | PF011 |
|---|---|---|
| A 的 Server1（16272） | 5 个营销客户（80%） | rtmk1～3（48%） |
| B 的 Server2（16273） | 5 个 OTP 客户（20%） | rtmk4～5 和 5 个 OTP 客户（52%） |
| 开始发送前 | 每个通道至少 1 个 bind（`vendor.minLinks` 默认 1，实际开始时只有 2 个） | 每个通道 6 个 bind 都连上（`vendor.minLinks=6`） |
