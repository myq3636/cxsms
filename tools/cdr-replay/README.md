# CDR 回放工具

设计见 `docs/CDR回放对比测试设计.md`；各阶段的说明和测试结果：`docs/CDR回放第一阶段说明.md`、`docs/CDR回放第二阶段说明.md`、`docs/CDR回放第三阶段说明.md`；回放环境的搭建和运行：`docs/CDR回放第四阶段回放环境部署.md`；对比和报告：`docs/CDR回放第五阶段说明.md`。

## 编译

```bash
./build.sh            # JDK 11 及以上，生成 cdr-replay.jar（不进 git）
java -cp cdr-replay.jar replay.CdrProfile --selftest
java -cp cdr-replay.jar replay.CdrExtract --selftest
java -cp cdr-replay.jar replay.ConfigSnapshot --selftest
java -cp cdr-replay.jar replay.ReplayRun --selftest
java -cp cdr-replay.jar replay.Compare --selftest
```

对着真的网关的测试：回归的 `ReplayChainIT`（`regression/run.sh ReplayChainIT`）。

只用 JDK，没有别的依赖。`src/replay/`：

| 类 | 阶段 | 作用 |
| --- | --- | --- |
| `Cdr` | — | CDR 的列、CSV 解析（带引号、跨行）、读目录和 .gz |
| `CdrProfile` | 1 | 按消息串起来，写流量画像（报告里没有号码、内容） |
| `CdrExtract` | 2 | 取出时间段内的消息，脱敏，写回放数据（JSON Lines） |
| `Masker` | 2 | 脱敏：号码保留前几位，内容按位置换成同类字符 |
| `ConfigSnapshot` | 2 | 线上配置改成回放环境用的，检查不会连到外面 |
| `ReplayRun` | 3 | 客户模拟器、通道模拟器：按回放数据发消息、按线上的结果回应，记录每条消息的经过 |
| `Compare` | 5 | 两次回放逐条对比（基线、候选、噪声、规则），写报告和明细 |
| `Smpp` | 3 | SMPP 的 PDU、submit_sm / deliver_sm、回执、GSM 7-bit、状态的对应 |
| `Json` | — | 小的 JSON 读写 |

## 第 1 阶段：流量画像

```bash
java -Xmx8g -cp cdr-replay.jar:/usr/local/a2p/Gmms/WEB-INF/lib/libphonenumber-8.13.10.jar replay.CdrProfile \
    --cm /usr/local/a2p/conf/cm.cfg [--from "yyyy-MM-dd HH:mm" --to …] [--sample N] --out profile.md <CDR 文件或目录>
```

| 选项 | 作用 |
| --- | --- |
| `--from` / `--to` | 只统计这段时间内收到（`IN_SUBMIT`）的消息；文件要多给前后一段 |
| `--sample N` | 按 MsgID 的哈希保留 1/N 的消息 |
| `--cm cm.cfg` | ssid 显示成名称 |
| `--out f.md` | 报告写到文件（默认标准输出） |
| `--examples N` | 每种经历给 N 个 MsgID 作例子（默认 3） |

## 第 2 阶段：回放数据和配置快照

```bash
java -cp cdr-replay.jar replay.CdrExtract --new-key key.hex
java -cp cdr-replay.jar replay.CdrExtract --key key.hex --from "…" --to "…" [--content mask|keep|length] \
    [--keep-digits 7] [--sample N] [--per-stratum N] --out replay.jsonl.gz <CDR 文件或目录>

cp target.properties.example target.properties   # 改成回放环境的值
java -cp cdr-replay.jar replay.ConfigSnapshot --conf /usr/local/a2p/conf --gmms /usr/local/a2p/Gmms/GmmsConfig.properties \
    --out snap --sim-host 127.0.0.1 --smpp-port 27001 --http-port 27080 --target target.properties [--env-conf dir] [--allow h,…]
```

**同一条消息的 CDR 可能在不同的 Core、不同的机器上**：一个集群所有 Core 的 CDR 要一起读。

**钥匙留在线上**；回放数据、配置快照按线上数据的要求保管（快照的目录只有自己能读）。

内存：画像每条消息约 1 KB（1180 万条约 6.7 GB）；取回放数据时整段时间的消息都在内存里，按小时分批取，或用 `--sample`、`--per-stratum`。

## 第 3 阶段：回放运行

```bash
java -cp cdr-replay.jar replay.ReplayRun --data replay.jsonl.gz --accounts snap/replay-accounts.json \
    --server host:port --vendor-port 27001 [--password replay] [--speed 1] [--window 100] \
    [--wait-bind 60] [--idle 60] [--max-wait S] --out run
```

`--vendor-port` 要和配置快照的 `--smpp-port` 一样；输出 `run/run.jsonl`（每条消息的经过）、`run/run-summary.md`。

## 第 5 阶段：对比和报告

```bash
java -Xmx4g -cp cdr-replay.jar replay.Compare --base runs/A1 --cand runs/B1 --noise runs/A2 [--rules expected.txt] --out cmp-A1-B1
```

输出 `report.md`（概况、噪声、未预期的差异、分布、新出现的错误日志、DR 时间、规则）和 `diffs.csv`（每处差异一行）。
