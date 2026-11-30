# PF010 两台机器的阶梯

流量、客户、通道和 `PF005_step` 一样（5 个营销客户 80%、5 个 OTP 客户 20%，每个客户 6 个 bind，通道 RTVM1、RTVO1 各 6 个 bind，都不限速；每档预热 60 秒、压 10 分钟、排空 3 分钟）。区别是 a2p 分在两台机器上（《性能测试部署与执行手册》第 10 节）：

| 机器 | 模块 | 其他 |
|---|---|---|
| A 172.19.4.38 | CoreEngine1、MultiSmppServer1（营销客户连这里，16272）、MultiSmppClient1、MsgQueueMonitor1 | Redis 主库、MySQL、压测工具 |
| B 172.19.4.39 | CoreEngine2、CoreEngine3、MultiSmppServer2（OTP 客户连这里，16273）、MultiSmppClient2、MsgQueueMonitor2 | Redis 从库 |

`customer.rtotN.host=172.19.4.39` 让 OTP 客户连 B。通道（压测工具扮演）在 A 的 27001，两台的 Client 都连过来。
