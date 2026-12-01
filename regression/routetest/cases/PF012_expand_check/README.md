# PF012 扩容验证

`PF011_2hosts_balanced` 的流量，营销客户 rtmk5 改连 B 的 MultiSmppServer3（16274），每档压 5 分钟、排空 2 分钟。用来验证《扩容操作手册》的步骤：扩容后 4 个 Core、3 个 Client、3 个 Server、submit / report MQ 各 4 个主库都分到流量，消息不丢。
