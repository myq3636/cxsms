package com.liugh.service.gwmetrics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The charts of the two pages and their curves (docs/designs/2026-11-25-gateway-metrics-chart-design.md, Surface).
 * System panels read gw_metric_*: a curve sums named metrics (SUM), or has one line per metric matching a prefix and a
 * suffix (EACH, the part between them as the key: a stream flow, a channel, a consumer), or one line per module
 * (MODULES), or one line per module and key (MODULE_EACH: a disk of a host); a RATIO curve divides two other curves of
 * the panel (%, right axis); a THRESHOLD curve is a gateway alert threshold the agents report (the highest of the hosts,
 * drawn dashed), and a panel may have fixed reference lines. The host panels read the windows of the agents' module
 * "host" (node = the host) only.
 * Ssid panels read gw_ssid_*: a curve sums actions of a stage.
 */
public final class GatewayMetricPanels {
    public enum Mode { SUM, EACH, MODULES, MODULE_EACH, RATIO, THRESHOLD }

    /** a fixed horizontal line of a panel (a guide such as 90 %) */
    public static final class RefLine {
        public final String label;
        public final double value;
        public final int yAxis;

        RefLine(String label, double value, int yAxis) {
            this.label = label;
            this.value = value;
            this.yAxis = yAxis;
        }
    }

    /** the module of the agents' own windows (gw-metrics-agent's HostSampler): host#{agent.host} */
    public static final String HOST_MODULE = "host";

    public static class Curve {
        public final String label;
        public final int kind;
        public final Mode mode;
        public final List<String> names;
        public final String prefix;
        public final String suffix;
        /** timers: avg, p50, p95, p99, max (null: the request's); gauges: avg or max */
        public final String stat;
        public final int yAxis;
        /** RATIO: the labels of the two curves */
        public final String over;
        public final String of;

        Curve(String label, int kind, Mode mode, List<String> names, String prefix, String suffix, String stat, int yAxis,
                String of, String over) {
            this.label = label;
            this.kind = kind;
            this.mode = mode;
            this.names = names;
            this.prefix = prefix;
            this.suffix = suffix;
            this.stat = stat;
            this.yAxis = yAxis;
            this.of = of;
            this.over = over;
        }

        /** the key of a metric for this curve ("" for SUM), null when it is not one of it */
        public String keyOf(String metric) {
            if (mode == Mode.RATIO) {
                return null;
            }
            if (names != null) {
                return names.contains(metric) ? "" : null;
            }
            if (!metric.startsWith(prefix) || !metric.endsWith(suffix) || metric.length() < prefix.length() + suffix.length()) {
                return null;
            }
            String k = metric.substring(prefix.length(), metric.length() - suffix.length());
            if (k.isEmpty()) {
                return null;
            }
            if (prefix.equals("client.vendor.submit_rtt.") && k.indexOf('.') >= 0) {
                return null;   // by bind
            }
            return mode == Mode.SUM ? "" : k;
        }
    }

    public static final class Panel {
        public final String id;
        public final String title;
        public final String unit;
        public final String unit2;
        public final List<Curve> curves;
        /** EACH curves: at most this many lines (by samples), 0 = all */
        public final int topN;
        /** the rssid filter of the page applies (one channel) */
        public final boolean byRssid;
        /** reads the hosts' windows (module host#...) only; the module filters of the page do not apply */
        public final boolean hosts;
        public final List<RefLine> refLines = new ArrayList<RefLine>();

        Panel(String id, String title, String unit, String unit2, int topN, boolean byRssid, Curve... curves) {
            this(id, title, unit, unit2, topN, byRssid, false, curves);
        }

        Panel(String id, String title, String unit, String unit2, int topN, boolean byRssid, boolean hosts, Curve... curves) {
            this.id = id;
            this.title = title;
            this.unit = unit;
            this.unit2 = unit2;
            this.topN = topN;
            this.byRssid = byRssid;
            this.hosts = hosts;
            this.curves = Collections.unmodifiableList(Arrays.asList(curves));
        }

        Panel ref(String label, double value, int yAxis) {
            refLines.add(new RefLine(label, value, yAxis));
            return this;
        }
    }

    static Curve sum(String label, int kind, String... names) {
        return new Curve(label, kind, Mode.SUM, Arrays.asList(names), null, null, null, 0, null, null);
    }

    static Curve sumOf(String label, int kind, String prefix, String suffix) {
        return new Curve(label, kind, Mode.SUM, null, prefix, suffix, null, 0, null, null);
    }

    static Curve each(int kind, String prefix, String suffix, String stat, int yAxis) {
        return new Curve("{key}", kind, Mode.EACH, null, prefix, suffix, stat, yAxis, null, null);
    }

    static Curve stat(String label, int kind, String name, String stat) {
        return new Curve(label, kind, Mode.SUM, Arrays.asList(name), null, null, stat, 0, null, null);
    }

    static Curve gaugeMax(String label, String... names) {
        return new Curve(label, GatewayMetricCatalog.GAUGE, Mode.SUM, Arrays.asList(names), null, null, "max", 0, null, null);
    }

    /** a gateway threshold (alert.*) reported by the agents: the highest of the hosts; none when no host reports one */
    static Curve threshold(String label, String name, int yAxis) {
        return new Curve(label, GatewayMetricCatalog.GAUGE, Mode.THRESHOLD, Arrays.asList(name), null, null, "avg", yAxis, null, null);
    }

    /** a line per module and key: "{module} {key}" */
    static Curve moduleEach(int kind, String prefix, String suffix, String stat, int yAxis) {
        return new Curve("{key}", kind, Mode.MODULE_EACH, null, prefix, suffix, stat, yAxis, null, null);
    }

    static Curve ratio(String label, String of, String over) {
        return new Curve(label, 0, Mode.RATIO, null, null, null, null, 1, of, over);
    }

    static Curve modules(String label, int kind, String name, int yAxis) {
        return new Curve(label, kind, Mode.MODULES, Arrays.asList(name), null, null, null, yAxis, null, null);
    }

    static final int C = GatewayMetricCatalog.COUNTER;
    static final int G = GatewayMetricCatalog.GAUGE;
    static final int T = GatewayMetricCatalog.TIMER;

    /** the Chinese names of the stream flows, consumers and defer reasons (the keys of EACH curves) */
    public static final Map<String, String> KEY_NAMES;
    static {
        Map<String, String> m = new HashMap<String, String>();
        m.put("server_to_core", "Server→Core（MT）");
        m.put("core_to_client", "Core→Client（MT）");
        m.put("core_to_http_submit", "Core→HTTP（MT）");
        m.put("core_to_http_dr", "Core→HTTP（DR）");
        m.put("result_to_core", "发送结果→Core");
        m.put("client_to_core", "供应商DR→Core");
        m.put("core_to_server", "Core→Server（DR）");
        m.put("mqm_to_core_submit", "MQM重试→Core（MT）");
        m.put("mqm_to_core_report", "MQM重试→Core（DR）");
        m.put("outbound_http", "HTTP外发任务");
        m.put("mt", "Core 路由MT");
        m.put("mqm", "Core MQM重试");
        m.put("result", "Core 发送结果");
        m.put("inbound_dr", "Core 供应商DR");
        m.put("client_out", "Client 发给供应商");
        m.put("server_dr", "Server 发给客户DR");
        m.put("http_submit", "HTTP 外发MT");
        m.put("http_dr", "HTTP 推送DR");
        m.put("xadd", "Stream 写");
        m.put("lua", "写结果并确认（Lua）");
        m.put("read", "批量读");
        // the keys of the host panels (host.{key}.used_pct, host.load.{key})
        m.put("cpu", "CPU");
        m.put("mem", "内存");
        m.put("disk", "磁盘");
        m.put("1m", "负载（1分钟）");
        KEY_NAMES = Collections.unmodifiableMap(m);
    }

    public static final Map<String, Panel> SYSTEM;
    static {
        Map<String, Panel> m = new LinkedHashMap<String, Panel>();
        add(m, new Panel("throughput", "吞吐", "TPS", null, 0, false,
                sum("客户提交MT", C, "business.server.submit.received"),
                sum("进入网关", C, "business.server.submit.accepted_to_redis"),
                sum("路由成功", C, "business.core.submit.routing_success"),
                sum("发给供应商", C, "business.client.submit.smpp_sent", "business.client.submit.http_sent"),
                sum("供应商DR", C, "business.client.dr.received"),
                sum("发给客户DR", C, "business.server.dr.sent_to_customer", "business.client.dr.sent_to_customer")));
        add(m, new Panel("failure", "失败", "TPS", "%", 0, false,
                sum("入口拒绝", C, "business.server.submit.rejected_before_redis"),
                sum("路由失败", C, "business.core.submit.routing_failed"),
                sum("发送失败", C, "business.client.submit.failed_before_response"),
                sum("DR发客户失败", C, "business.server.dr.failed_to_customer", "business.client.dr.failed_to_customer"),
                new Curve("Stream异常", C, Mode.SUM, null, "stream.", "", null, 0, null, null) {
                    @Override
                    public String keyOf(String metric) {
                        return (metric.startsWith("stream.out.") && metric.endsWith(".write_fail"))
                                || (metric.startsWith("stream.in.") && (metric.endsWith(".ack_fail") || metric.endsWith(".dead_letter")))
                                ? "" : null;
                    }
                },
                sumOf("消费失败", C, "consumer.process.", ".fail"),
                // the ratios of their own denominators (not drawn)
                sum("_received", C, "business.server.submit.received"),
                sum("_core_received", C, "business.core.submit.received_from_stream"),
                ratio("拒绝率", "入口拒绝", "_received"),
                ratio("路由失败率", "路由失败", "_core_received")));
        // the DR results (docs/DR结果监控设计.md, gateway DrResultMetrics): the customers' DRs, the channels' DRs
        add(m, new Panel("drCustomer", "给客户的DR结果", "TPS", "%", 0, false,
                sum("成功", C, "business.core.outdr.success"),
                sum("失败", C, "business.core.outdr.fail"),
                sum("过期补发", C, "business.core.outdr.expiry_expired", "business.core.outdr.expiry_delivered", "business.core.outdr.expiry_undeliv"),
                sum("送达客户失败", C, "business.core.outdr.give_up"),
                sum("没要DR", C, "business.core.outdr.no_request"),
                sum("应回", C, "business.core.outdr.expected"),
                sum("其中假DR", C, "business.core.outdr.fake_success", "business.core.outdr.fake_fail"),
                sum("_done", C, "business.core.outdr.success", "business.core.outdr.fail"),
                sum("_all", C, "business.core.outdr.success", "business.core.outdr.fail", "business.core.outdr.expiry_expired",
                        "business.core.outdr.expiry_delivered", "business.core.outdr.expiry_undeliv"),
                ratio("成功率", "成功", "_done"),
                ratio("补发占比", "过期补发", "_all")));
        add(m, new Panel("drChannel", "通道回的DR结果", "TPS", "%", 0, false,
                sum("成功", C, "business.core.indr.success"),
                sum("失败", C, "business.core.indr.fail"),
                sum("到期未回", C, "business.core.indr.none"),
                sum("到期后才回", C, "business.core.indr.late"),
                sum("应回", C, "business.core.indr.expected"),
                sum("_done", C, "business.core.indr.success", "business.core.indr.fail"),
                ratio("成功率", "成功", "_done"),
                ratio("回收率", "_done", "应回")));
        add(m, new Panel("flow", "流控", "次/秒", "ms", 0, false,
                sum("发送窗口满", C, "business.client.submit.window_full"),
                sum("DR窗口满", C, "business.server.dr.window_full"),
                each(T, "defer.wait.", "", null, 1)));
        add(m, new Panel("backlog", "Stream积压", "条", null, 0, false,
                each(G, "redis.stream.", ".xlen", "max", 0)));
        add(m, new Panel("pending", "待确认", "条", null, 0, false,
                each(G, "redis.stream.", ".pending", "max", 0),
                new Curve("门铃丢失", G, Mode.SUM, null, "redis.stream.", ".doorbell_missing", "max", 0, null, null)));
        add(m, new Panel("lag", "排队延迟", "ms", null, 0, false, each(T, "stream.lag.", "", null, 0),
                threshold("告警阈值", "alert.stream_lag_ms", 0)));
        add(m, new Panel("e2e", "端到端", "ms", null, 0, false,
                stat("MT avg", T, "e2e.submit", "avg"), stat("MT p95", T, "e2e.submit", "p95"), stat("MT p99", T, "e2e.submit", "p99"),
                stat("DR avg", T, "e2e.dr", "avg"), stat("DR p95", T, "e2e.dr", "p95"), stat("DR p99", T, "e2e.dr", "p99")));
        add(m, new Panel("vendorRtt", "供应商响应", "ms", null, 10, true, each(T, "client.vendor.submit_rtt.", "", null, 0),
                threshold("告警阈值", "alert.vendor_rtt_ms", 0)));
        add(m, new Panel("vendorDr", "供应商回DR延迟", "ms", null, 10, true, each(T, "core.vendor.dr_latency.", "", null, 0)));
        add(m, new Panel("consumer", "处理耗时", "ms", null, 0, false, new Curve("{key}", T, Mode.EACH, null, "consumer.", "", null, 0, null, null) {
            @Override
            public String keyOf(String metric) {
                return metric.startsWith("consumer.process.") || metric.endsWith(".pool.queued") || metric.endsWith(".pool.active")
                        ? null : super.keyOf(metric);
            }
        }));
        add(m, new Panel("redisOp", "Redis操作", "ms", null, 0, false, each(T, "redis.op.", "", null, 0)));
        add(m, new Panel("dbOp", "DB操作", "ms", null, 0, false, each(T, "db.op.", "", null, 0)));
        // thread counts (tens to hundreds) on the right axis, so the queues (mostly under 10) are not flat on the bottom
        add(m, new Panel("resource", "资源", "个", "线程数", 0, false,
                new Curve("DB等连接", G, Mode.SUM, null, "db.pool.", ".waiting", "max", 0, null, null),
                new Curve("DB活跃连接", G, Mode.SUM, null, "db.pool.", ".active", "max", 0, null, null),
                gaugeMax("异步SQL排队", "db.async_sql.queued"),
                new Curve("线程池排队", G, Mode.SUM, null, "consumer.", ".pool.queued", "max", 0, null, null),
                gaugeMax("等供应商响应", "smpp.pending.submit.pending"),
                gaugeMax("等客户响应", "smpp.pending.dr.pending"),
                gaugeMax("假DR计时中", "fakedr.timeout.timing"),
                modules("JVM线程 {key}", G, "jvm.thread.count", 1),
                threshold("DB等连接告警阈值", "alert.db_pool_waiting", 0)));
        // the gateway's own JVM (2026-12-09): heap of -Xmx and the module's CPU of the machine; GC per 30 s window
        add(m, new Panel("jvm", "JVM 堆内存与CPU", "%", null, 0, false,
                modules("堆使用率 {key}", G, "jvm.heap.used_pct", 0),
                modules("进程CPU {key}", G, "jvm.cpu.process_pct", 0)).ref("90%", 90, 0));
        add(m, new Panel("gc", "GC（每30秒窗口）", "ms", "次", 0, false,
                modules("GC耗时 {key}", G, "jvm.gc.time_ms", 0),
                modules("GC次数 {key}", G, "jvm.gc.count", 1)));
        // the machines (gw-metrics-agent's host windows)
        add(m, new Panel("host", "机器 CPU、内存、磁盘", "%", "负载", 0, false, true,
                moduleEach(G, "host.", ".used_pct", null, 0),
                moduleEach(G, "host.load.", "", null, 1)).ref("90%", 90, 0));
        add(m, new Panel("redisMem", "Redis 内存", "MB", null, 0, false, true,
                moduleEach(G, "redis.mem.", ".used_mb", null, 0)));
        SYSTEM = Collections.unmodifiableMap(m);
    }

    private static void add(Map<String, Panel> m, Panel p) {
        m.put(p.id, p);
    }

    // ---------------------------------------------------------------- by ssid

    public static final class SsidCurve {
        public final String label;
        public final String stage;
        public final List<String> actions;
        public final String of;
        public final String over;
        public final int yAxis;

        SsidCurve(String label, String stage, List<String> actions, String of, String over, int yAxis) {
            this.label = label;
            this.stage = stage;
            this.actions = actions;
            this.of = of;
            this.over = over;
            this.yAxis = yAxis;
        }

        public boolean isRatio() {
            return of != null;
        }
    }

    public static final class SsidPanel {
        public final String id;
        public final String title;
        public final String unit2;
        public final List<SsidCurve> curves;

        SsidPanel(String id, String title, String unit2, SsidCurve... curves) {
            this.id = id;
            this.title = title;
            this.unit2 = unit2;
            this.curves = Collections.unmodifiableList(Arrays.asList(curves));
        }

        public List<String> stages() {
            List<String> s = new ArrayList<String>();
            for (SsidCurve c : curves) {
                if (c.stage != null && !s.contains(c.stage)) {
                    s.add(c.stage);
                }
            }
            return s;
        }
    }

    static SsidCurve sc(String label, String stage, String... actions) {
        return new SsidCurve(label, stage, Arrays.asList(actions), null, null, 0);
    }

    static SsidCurve hidden(String label, String stage, String... actions) {
        return new SsidCurve("_" + label, stage, Arrays.asList(actions), null, null, 0);
    }

    static SsidCurve sratio(String label, String of, String over) {
        return new SsidCurve(label, null, null, of, over, 1);
    }

    /** customer view (ossid): insubmit and outdr */
    public static final Map<String, SsidPanel> CUSTOMER;
    /** channel view (rssid): outsubmit and indr */
    public static final Map<String, SsidPanel> CHANNEL;
    static {
        Map<String, SsidPanel> c = new LinkedHashMap<String, SsidPanel>();
        c.put("funnel", new SsidPanel("funnel", "客户MT漏斗", null,
                sc("收到", "insubmit", "received"), sc("进入网关", "insubmit", "accepted_to_redis"),
                sc("Core读到", "insubmit", "received_from_stream"), sc("拒绝", "insubmit", "rejected_before_redis"),
                sc("路由失败", "insubmit", "routing_failed")));
        c.put("ratio", new SsidPanel("ratio", "拒绝率、路由失败率", "%",
                hidden("received", "insubmit", "received"), hidden("rejected", "insubmit", "rejected_before_redis"),
                hidden("core", "insubmit", "received_from_stream"), hidden("failed", "insubmit", "routing_failed"),
                sratio("拒绝率", "_rejected", "_received"), sratio("路由失败率", "_failed", "_core")));
        c.put("dr", new SsidPanel("dr", "客户DR下发", null,
                sc("生成DR", "outdr", "routed_to_redis"), sc("发给客户", "outdr", "sent_to_customer"),
                sc("发送失败", "outdr", "failed_to_customer"), sc("写失败转DB", "outdr", "routing_failed")));
        c.put("drWindow", new SsidPanel("drWindow", "客户DR窗口满（次）", null, sc("窗口满", "outdr", "window_full")));
        c.put("drResult", new SsidPanel("drResult", "客户DR结果", "%",
                sc("成功", "outdr", "success"), sc("失败", "outdr", "fail"),
                sc("过期补发", "outdr", "expiry_expired", "expiry_delivered", "expiry_undeliv"),
                sc("送达客户失败", "outdr", "give_up"), sc("没要DR", "outdr", "no_request"), sc("应回", "outdr", "expected"),
                hidden("done", "outdr", "success", "fail"), sratio("成功率", "成功", "_done")));
        CUSTOMER = Collections.unmodifiableMap(c);

        Map<String, SsidPanel> h = new LinkedHashMap<String, SsidPanel>();
        h.put("funnel", new SsidPanel("funnel", "通道MT漏斗", null,
                sc("Core路由", "outsubmit", "routed_to_redis"), sc("Client读到", "outsubmit", "received_from_stream"),
                sc("发给供应商", "outsubmit", "smpp_sent", "http_sent"), sc("收到响应", "outsubmit", "response_received"),
                sc("发送失败", "outsubmit", "failed_before_response")));
        h.put("flow", new SsidPanel("flow", "通道流控（次）", null,
                sc("窗口满", "outsubmit", "window_full"), sc("bind限速", "outsubmit", "bind_throttled")));
        h.put("drReturn", new SsidPanel("drReturn", "通道DR回收", "%",
                sc("收到DR", "indr", "received"), sc("Core处理", "indr", "processed"),
                hidden("sent", "outsubmit", "smpp_sent", "http_sent"), sratio("DR回收比", "收到DR", "_sent")));
        h.put("drResult", new SsidPanel("drResult", "通道DR结果", "%",
                sc("成功", "indr", "success"), sc("失败", "indr", "fail"), sc("到期未回", "indr", "none"),
                sc("到期后才回", "indr", "late"), sc("应回", "indr", "expected"),
                hidden("done", "indr", "success", "fail"), sratio("成功率", "成功", "_done"), sratio("回收率", "_done", "应回")));
        CHANNEL = Collections.unmodifiableMap(h);
    }

    private GatewayMetricPanels() {
    }
}
