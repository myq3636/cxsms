# PF013 多连接：2000 个客户、2000 个通道，各 4 个 bind

由 `bin/gen_multiconn_case.py 2000 4 9000 12 PF013_2hosts_2000x2000 172.19.4.39 10 8` 生成，不要手改。偶数序号的客户连 172.19.4.39:16273（B 的 MultiSmppServer2，两台机器）。

- `conf.sed/log4j2.xml`：压测期间 `com.king` 用 info 级别（trace 每个 Core 约 2.5 分钟写 1 GB，写日志的锁挡住 Server、Client 的工作线程；跑完 `run_case.sh` 放回）。
- `gmms.append`：`StreamShardsDefault=12`，每个客户、通道的 stream 只用 12 个分片（0 = 全部 64 个，即改进前的样子；《多连接性能分析与优化设计》3.1）。

- 客户 `rtc0001`～`rtc2000`（CCBSSID 20001～22000），每个 4 个 bind（`IncomingConnection` 的 `SessionNumber=4`，测试工具 `soak.binds=4`）；序号为奇数的连 MultiSmppServer1（16272），偶数的连 MultiSmppServer2（16273），每个 Server 1000 个客户、4000 个 bind。
- 通道 `rtv0001`～`rtv2000`（CCBSSID 30001～32000），每个 4 个 bind（`SessionNumber=4` 是整个通道的会话数，两个 Client 各 2 个），每个 Client 4000 个 bind，都连测试工具的 27001。测试工具等每个通道 4 个 bind 都到齐（`vendor.minLinks`，最多等 30 分钟）才开始发。
- 路由：号码前缀 `87` + 4 位序号 → 同序号的通道；客户 i 只发 `87{i:04d}` 开头的号码，所以每个通道的流量来自一个客户。
- 流量只由前 10 个客户发、到前 10 个通道（它们各 8 个 bind），每个约 900 TPS；其余 1990 个客户、通道只建连接、不发消息（`customers.idle`）。每档时长见 `soak.durationSec`（预热 60 秒，排空 300 秒）。

运行：`bin/perf_step.sh cases/PF008_multiconn "1000 2000 ..." --no-replicas`（《性能测试部署与执行手册》4.2）。测试工具每个连接一个线程（2 × 8000 个连接），运行前 `vm.max_map_count` 要调大（默认 65530 不够）。
