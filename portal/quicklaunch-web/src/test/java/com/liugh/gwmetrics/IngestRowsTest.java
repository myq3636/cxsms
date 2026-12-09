package com.liugh.gwmetrics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Date;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.liugh.entity.gwmetrics.GwRows;
import com.liugh.service.gwmetrics.GatewayMetricCatalog;
import com.liugh.service.gwmetrics.IngestRows;

/** one batch of gw-metrics-agent turned into rows: catalog, conversions, adding up, only the new windows */
public class IngestRowsTest {
    static final long T = 1795600040000L;   // a window ending at :20 of a minute (and 2:20 into five)

    static String window(String module, String node, long ts) {
        return "{\"module\":\"" + module + "\",\"node\":\"" + node + "\",\"ts\":" + ts + ",\"window\":30,"
                + "\"tps\":{\"business.server.submit.received\":120.50,\"stream.in.submit.read\":99.0,\"stream.out.dr.write_fail\":0.03},"
                + "\"ssid\":{\"ssid.9995.insubmit.received\":3.10,\"ssid.9991.outsubmit.smpp_sent\":0.03,\"ssid.x.indr.received\":1},"
                + "\"gauge\":{\"redis.stream.server_to_core.xlen\":7,\"jvm.thread.count\":40,\"jvm.thread.peak_count\":400},"
                + "\"timer\":{\"stream.lag.server_to_core\":{\"count\":4,\"avg\":2.5,\"p50\":2.0,\"p95\":8.0,\"p99\":9.0,\"max\":10.0},"
                + "\"client.vendor.submit_rtt.81.bind1\":{\"count\":1,\"avg\":1,\"p50\":1,\"p95\":1,\"p99\":1,\"max\":1},"
                + "\"e2e.submit\":{\"count\":0,\"avg\":0,\"p50\":0,\"p95\":0,\"p99\":0,\"max\":0}}}";
    }

    static JSONObject batch(String... windows) {
        return JSON.parseObject("{\"host\":\"gw1\",\"agentVersion\":\"1.0.0\",\"batchId\":7,\"windows\":[" + String.join(",", windows)
                + "],\"alerts\":[{\"module\":\"multismppclient1\",\"ts\":" + T + ",\"alert\":\"vendor_rtt\",\"metric\":\"multismppclient1.client.vendor.submit_rtt.81\",\"value\":250.85,\"threshold\":100.0}],"
                + "\"heartbeat\":{\"files\":[{\"name\":\"a\",\"lagBytes\":100},{\"name\":\"b\",\"lagBytes\":-1}],\"outboxWindows\":3,"
                + "\"retrying\":true,\"lastError\":\"HTTP 503\",\"skippedKvLines\":2,\"badLines\":1,"
                + "\"gaps\":[{\"file\":\"CoreEngine1_metrics.log\",\"module\":\"coreengine1\",\"from\":1,\"to\":2,\"reason\":\"gone\"}]}}");
    }

    static Set<String> all(IngestRows r) {
        Set<String> s = new HashSet<String>();
        for (GwRows.WindowKey k : r.windowKeys()) {
            s.add(k.key());
        }
        return s;
    }

    static GwRows.Metric metric(IngestRows.Accumulated a, String name) {
        for (GwRows.Metric m : a.metrics) {
            if (m.metric.equals(name)) {
                return m;
            }
        }
        return null;
    }

    @Test
    public void catalogKeepsThePanelsMetricsOnly() {
        assertTrue(GatewayMetricCatalog.keep(GatewayMetricCatalog.COUNTER, "business.server.submit.received"));
        assertTrue(GatewayMetricCatalog.keep(GatewayMetricCatalog.COUNTER, "stream.out.dr.write_fail"));
        assertFalse(GatewayMetricCatalog.keep(GatewayMetricCatalog.COUNTER, "stream.in.submit.read"));
        assertTrue(GatewayMetricCatalog.keep(GatewayMetricCatalog.GAUGE, "jvm.thread.count"));
        assertFalse(GatewayMetricCatalog.keep(GatewayMetricCatalog.GAUGE, "jvm.thread.peak_count"));
        assertTrue(GatewayMetricCatalog.keep(GatewayMetricCatalog.TIMER, "client.vendor.submit_rtt.81"));
        assertFalse("by bind", GatewayMetricCatalog.keep(GatewayMetricCatalog.TIMER, "client.vendor.submit_rtt.81.bind1"));
        assertFalse("kind matters", GatewayMetricCatalog.keep(GatewayMetricCatalog.GAUGE, "business.server.submit.received"));
    }

    @Test
    public void countersGaugesTimersAndSsidCountsOfTheNewWindows() {
        IngestRows r = IngestRows.parse(batch(window("coreengine1", "0", T), window("coreengine1", "0", T + 30000),
                window("multismppserver1", "2", T)), "gw1", new Date());
        assertEquals(3, r.windowCount());
        IngestRows.Accumulated a = r.forNew(all(r));
        assertEquals(3, a.taken);

        // T and T + 30 s (ends :20 and :50) fall in the same minute: added up
        GwRows.Metric rx = null;
        for (GwRows.Metric m : a.metrics) {
            if (m.metric.equals("business.server.submit.received") && m.module.equals("coreengine1")) {
                rx = m;
            }
        }
        assertEquals(120.5 * 30 * 2, rx.vSum, 1e-9);
        assertEquals(60, rx.vN);
        assertEquals(120.5, rx.vMax, 1e-9);
        assertEquals(IngestRows.MINUTE * ((T - 1) / IngestRows.MINUTE), rx.bucketTime.getTime());
        assertEquals("node not 0: module#node", 1, a.metrics.stream().filter(m -> m.module.equals("multismppserver1#2")
                && m.metric.equals("business.server.submit.received")).count());
        assertNull("not in the catalog", metric(a, "stream.in.submit.read"));
        assertNull(metric(a, "jvm.thread.peak_count"));
        assertNull("by bind", metric(a, "client.vendor.submit_rtt.81.bind1"));
        assertNull("count 0", metric(a, "e2e.submit"));

        GwRows.Metric xlen = metric(a, "redis.stream.server_to_core.xlen");
        assertEquals(GatewayMetricCatalog.GAUGE, xlen.kind);
        GwRows.Metric lag = null;
        for (GwRows.Metric m : a.metrics) {
            if (m.metric.equals("stream.lag.server_to_core") && m.module.equals("coreengine1")) {
                lag = m;
            }
        }
        assertEquals(8, lag.vN);
        assertEquals(2.5 * 4 * 2, lag.vSum, 1e-9);
        assertEquals(2.0 * 4 * 2, lag.p50Sum, 1e-9);
        assertEquals(8.0, lag.p95, 1e-9);
        assertEquals(10.0, lag.vMax, 1e-9);
        assertNull("counters have no percentiles", rx.p95);

        // ssid: per second x 30, rounded, summed over the modules and windows of the five minutes
        GwRows.Ssid ins = null, outs = null;
        for (GwRows.Ssid s : a.ssids) {
            if (s.stage.equals("insubmit") && s.ssid == 9995) {
                ins = s;
            }
            if (s.stage.equals("outsubmit") && s.ssid == 9991) {
                outs = s;
            }
        }
        assertEquals(93 * 3, ins.cnt);
        assertEquals("0.03/s x 30 = 0.9 -> 1 message", 3, outs.cnt);
        assertEquals("received", ins.action);
        assertEquals("ssid not a number: skipped", 2, a.ssids.size());
        assertEquals(1, a.metricBuckets.size());
        assertEquals(1, a.ssidBuckets.size());
    }

    @Test
    public void onlyTheNewWindowsAreAdded() {
        IngestRows r = IngestRows.parse(batch(window("coreengine1", "0", T), window("coreengine1", "0", T + 30000)), "gw1", new Date());
        Set<String> fresh = new HashSet<String>();
        fresh.add("coreengine1|0|" + (T + 30000));
        IngestRows.Accumulated a = r.forNew(fresh);
        assertEquals(1, a.taken);
        assertEquals(120.5 * 30, metric(a, "business.server.submit.received").vSum, 1e-9);
        assertEquals(0, r.forNew(new HashSet<String>()).metrics.size());
    }

    @Test
    public void alertsGapsAndTheHeartbeat() {
        IngestRows r = IngestRows.parse(batch(), "gw1", new Date(5));
        assertEquals(1, r.alerts().size());
        assertEquals("vendor_rtt", r.alerts().get(0).alert);
        assertEquals(250.85, r.alerts().get(0).value, 1e-9);
        assertEquals(1, r.gaps().size());
        assertEquals("CoreEngine1_metrics.log", r.gaps().get(0).file);
        GwRows.Agent ag = r.agent();
        assertEquals("gw1", ag.host);
        assertEquals("1.0.0", ag.version);
        assertEquals("the -1 of a rolled file not counted", 100, ag.lagBytes);
        assertEquals(3, ag.outboxWindows);
        assertTrue(ag.retrying);
        assertEquals(2, ag.skippedKvLines);
        assertTrue(ag.heartbeat.contains("\"files\""));
    }

    @Test
    public void windowsWithoutModuleOrTsAreSkipped() {
        IngestRows r = IngestRows.parse(batch("{\"ts\":1}", "{\"module\":\"m\"}", window("m", "0", T)), "gw1", new Date());
        assertEquals(1, r.windowCount());
    }

    @Test
    public void aWindowEndingOnTheMinuteBelongsToTheMinuteBefore() {
        long onTheMinute = 1795600020000L;   // 1795600020000 % 60000 == 0: the window covered the 30 s before it
        IngestRows r = IngestRows.parse(batch(window("m", "0", onTheMinute), window("m", "0", onTheMinute + 30000)), "gw1", new Date());
        IngestRows.Accumulated a = r.forNew(all(r));
        assertEquals("two minutes", 2, a.metricBuckets.size());
        assertEquals(onTheMinute - IngestRows.MINUTE, a.metricBuckets.iterator().next().getTime());
    }

    @Test
    public void partsOfOneWindowSentAsTwoEntriesCountOnceAndAddUp() {
        IngestRows r = IngestRows.parse(batch(window("m", "0", T), window("m", "0", T)), "gw1", new Date());
        assertEquals(1, r.windowCount());
        assertEquals(1, r.windowKeys().size());
        IngestRows.Accumulated a = r.forNew(all(r));
        assertEquals(1, a.taken);
        assertEquals(120.5 * 30 * 2, metric(a, "business.server.submit.received").vSum, 1e-9);
    }
}
