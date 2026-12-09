package com.liugh.service.gwmetrics;

/**
 * The system metrics kept (docs/designs/2026-11-25-gateway-metrics-chart-design.md, Surface: the catalog of the
 * panels). Names without the module prefix, as gw-metrics-agent sends them; everything else of a window is dropped.
 * The query side reads the same names. Adding a curve: add its rule here.
 */
public final class GatewayMetricCatalog {
    public static final int COUNTER = 1;
    public static final int GAUGE = 2;
    public static final int TIMER = 3;

    private GatewayMetricCatalog() {
    }

    /** rule: kind, name prefix, name suffix ("" = any) */
    private static final Object[][] RULES = {
        // counters (TPS)
        { COUNTER, "business.", "" },
        { COUNTER, "stream.out.", ".write_fail" },
        { COUNTER, "stream.in.", ".ack_fail" },
        { COUNTER, "stream.in.", ".dead_letter" },
        { COUNTER, "consumer.process.", ".fail" },
        { COUNTER, "consumer.process.", ".window_full" },
        // gauges
        { GAUGE, "redis.stream.", ".xlen" },
        { GAUGE, "redis.stream.", ".pending" },
        { GAUGE, "redis.stream.", ".doorbell_missing" },
        { GAUGE, "db.pool.", ".waiting" },
        { GAUGE, "db.pool.", ".active" },
        { GAUGE, "db.pool.", ".max" },
        { GAUGE, "db.async_sql.queued", "" },
        { GAUGE, "consumer.", ".pool.queued" },
        { GAUGE, "consumer.", ".pool.active" },
        { GAUGE, "smpp.pending.submit.pending", "" },
        { GAUGE, "smpp.pending.dr.pending", "" },
        { GAUGE, "jvm.thread.count", "" },
        { GAUGE, "jvm.heap.", "" },
        { GAUGE, "jvm.gc.", "" },
        { GAUGE, "jvm.cpu.", "" },
        // the agents' host windows (module host#{host})
        { GAUGE, "host.", "" },
        { GAUGE, "redis.mem.", "" },
        { GAUGE, "alert.", "" },     // the gateway's Metrics.Alert.* thresholds, as the agent read them
        { GAUGE, "fakedr.timeout.timing", "" },
        // timers
        { TIMER, "stream.lag.", "" },
        { TIMER, "e2e.", "" },
        { TIMER, "client.vendor.submit_rtt.", "" },
        { TIMER, "core.vendor.dr_latency.", "" },
        { TIMER, "consumer.", "" },
        { TIMER, "redis.op.", "" },
        { TIMER, "db.op.", "" },
        { TIMER, "defer.wait.", "" },
    };

    private static final String RTT = "client.vendor.submit_rtt.";

    public static boolean keep(int kind, String name) {
        if (name == null) {
            return false;
        }
        if (kind == TIMER && name.startsWith(RTT) && name.indexOf('.', RTT.length()) >= 0) {
            return false;   // by bind (Metrics.Bind.Enable): not kept, the channel's own is
        }
        for (Object[] r : RULES) {
            if ((Integer) r[0] == kind && name.startsWith((String) r[1]) && name.endsWith((String) r[2])) {
                return true;
            }
        }
        return false;
    }
}
