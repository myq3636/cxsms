package com.liugh.gwmetrics;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

import org.junit.Test;

import com.liugh.entity.gwmetrics.GwRows;
import com.liugh.service.gwmetrics.GatewayMetricCatalog;
import com.liugh.service.gwmetrics.GatewayMetricPanels;
import com.liugh.service.gwmetrics.GatewayMetricsPeriod;
import com.liugh.service.gwmetrics.GatewayMetricsSettings;
import com.liugh.service.gwmetrics.GatewayMetricsTables;
import com.liugh.service.gwmetrics.GatewayMetricsWindow;
import com.liugh.service.gwmetrics.SeriesBuilder;

/** the lines of the panels from stored rows, the periods and buckets, the settings of several hosts */
public class GatewayMetricsQueryTest {
    static final Date B0 = GatewayMetricsTables.floor(new Date(1795600000000L), GatewayMetricsTables.MINUTE);
    static final Date B1 = new Date(B0.getTime() + GatewayMetricsTables.MINUTE);
    static final Date B2 = new Date(B1.getTime() + GatewayMetricsTables.MINUTE);
    static final List<Date> BUCKETS = Arrays.asList(B0, B1, B2);

    static GwRows.Point p(Date b, String module, String metric, int kind, double s, long n, double mx, Double p50, Double p95) {
        GwRows.Point r = new GwRows.Point();
        r.bucket = b;
        r.module = module;
        r.metric = metric;
        r.kind = kind;
        r.s = s;
        r.n = n;
        r.mx = mx;
        r.p50 = p50;
        r.p95 = p95;
        r.p99 = p95;
        return r;
    }

    static SeriesBuilder.Line line(List<SeriesBuilder.Line> ls, String name) {
        for (SeriesBuilder.Line l : ls) {
            if (l.name.equals(name)) {
                return l;
            }
        }
        return null;
    }

    @Test
    public void countersAreTpsOverAllModulesAndMissingBucketsAreNull() {
        List<GwRows.Point> rows = new ArrayList<GwRows.Point>();
        rows.add(p(B0, "multismppserver1", "business.server.submit.received", GatewayMetricCatalog.COUNTER, 6000, 60, 110, null, null));
        rows.add(p(B0, "multismppserver2", "business.server.submit.received", GatewayMetricCatalog.COUNTER, 3000, 60, 55, null, null));
        rows.add(p(B2, "multismppclient1", "business.client.submit.smpp_sent", GatewayMetricCatalog.COUNTER, 1200, 60, 21, null, null));
        rows.add(p(B2, "multismppclient1", "business.client.submit.http_sent", GatewayMetricCatalog.COUNTER, 600, 60, 11, null, null));
        List<SeriesBuilder.Line> ls = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("throughput"), rows, BUCKETS, 60, "p95");
        assertArrayEquals(new Double[] { 150.0, null, null }, line(ls, "客户提交MT").data);
        assertArrayEquals("smpp + http", new Double[] { null, null, 30.0 }, line(ls, "发给供应商").data);
        assertArrayEquals("a curve without data is still drawn", new Double[] { null, null, null }, line(ls, "供应商DR").data);
        assertEquals(6, ls.size());
    }

    @Test
    public void countersAreZeroInTheBucketsTheModulesReportedIn() {
        List<GwRows.Point> rows = new ArrayList<GwRows.Point>();
        rows.add(p(B0, "multismppserver1", "business.server.submit.received", GatewayMetricCatalog.COUNTER, 60, 60, 1, null, null));
        rows.add(p(B0, "multismppclient1", "e2e.submit", GatewayMetricCatalog.TIMER, 300, 3, 120, 90.0, 110.0));
        boolean[] reported = { true, true, false };
        List<SeriesBuilder.Line> ls = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("throughput"), rows, BUCKETS, 60, "p95", reported);
        assertArrayEquals("B1 reported without the counter: 0; B2 not reported: null", new Double[] { 1.0, 0.0, null },
                line(ls, "客户提交MT").data);
        assertArrayEquals("a curve without any data is 0 where the modules reported", new Double[] { 0.0, 0.0, null },
                line(ls, "供应商DR").data);
        List<SeriesBuilder.Line> e2e = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("e2e"), rows, BUCKETS, 60, "p95", reported);
        assertArrayEquals("a timer without samples is not 0", new Double[] { 110.0, null, null }, line(e2e, "MT p95").data);
        List<SeriesBuilder.Line> f = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("failure"), rows, BUCKETS, 60, "p95", reported);
        assertArrayEquals("0 of 1 is 0 %, 0 of 0 has no rate", new Double[] { 0.0, null, null }, line(f, "拒绝率").data);
        rows.clear();
        rows.add(p(B0, "multismppserver1", "business.server.submit.received", GatewayMetricCatalog.COUNTER, 1, 60, 1, null, null));
        assertEquals("a rate to 4 decimals: 1 a minute is 0.0167/s, x 60 on the page is 1.0, not 1.2",
                0.0167, line(SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("throughput"), rows, BUCKETS, 60, "p95"), "客户提交MT").data[0], 1e-9);
    }

    @Test
    public void jvmAndHostMetricsAreKeptAndDrawnPerModuleOrHost() {
        for (String n : new String[] { "jvm.heap.used_pct", "jvm.gc.time_ms", "jvm.cpu.process_pct", "host.cpu.used_pct",
                "host.disk.mnt.used_pct", "host.load.1m", "redis.mem.8386.used_mb" }) {
            assertTrue(n, GatewayMetricCatalog.keep(GatewayMetricCatalog.GAUGE, n));
        }
        List<GwRows.Point> rows = new ArrayList<GwRows.Point>();
        rows.add(p(B0, "coreengine1#1", "jvm.heap.used_pct", GatewayMetricCatalog.GAUGE, 80, 2, 50, null, null));
        rows.add(p(B0, "coreengine2#2", "jvm.heap.used_pct", GatewayMetricCatalog.GAUGE, 120, 2, 70, null, null));
        List<SeriesBuilder.Line> jvm = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("jvm"), rows, BUCKETS, 60, "p95");
        assertEquals("a line a module, its average", 40.0, line(jvm, "堆使用率 coreengine1#1").data[0], 1e-9);
        assertEquals(60.0, line(jvm, "堆使用率 coreengine2#2").data[0], 1e-9);

        rows.clear();
        rows.add(p(B0, "host#gw-test-1", "host.cpu.used_pct", GatewayMetricCatalog.GAUGE, 40, 2, 30, null, null));
        rows.add(p(B0, "host#gw-test-1", "host.disk.mnt.used_pct", GatewayMetricCatalog.GAUGE, 80, 2, 40, null, null));
        rows.add(p(B0, "host#gw-test-2", "host.disk.mnt.used_pct", GatewayMetricCatalog.GAUGE, 120, 2, 60, null, null));
        rows.add(p(B0, "host#gw-test-2", "host.disk.mnt.used_gb", GatewayMetricCatalog.GAUGE, 999, 2, 999, null, null));
        rows.add(p(B0, "host#gw-test-2", "host.load.1m", GatewayMetricCatalog.GAUGE, 3, 2, 2, null, null));
        GatewayMetricPanels.Panel host = GatewayMetricPanels.SYSTEM.get("host");
        assertTrue("reads the hosts only", host.hosts);
        List<SeriesBuilder.Line> hs = SeriesBuilder.build(host, rows, BUCKETS, 60, "p95", new boolean[] { true, true, true });
        assertEquals("a line a host and key, not summed over the hosts", 4, hs.size());
        assertEquals(20.0, line(hs, "gw-test-1 CPU").data[0], 1e-9);
        assertEquals(40.0, line(hs, "gw-test-1 磁盘 mnt").data[0], 1e-9);
        assertEquals(60.0, line(hs, "gw-test-2 磁盘 mnt").data[0], 1e-9);
        assertNull("a gauge is not made 0", line(hs, "gw-test-2 磁盘 mnt").data[1]);
        assertEquals("load on the right axis", 1, line(hs, "gw-test-2 负载（1分钟）").yAxis);
    }

    @Test
    public void thresholdsAreTheHighestOfTheHostsAndModulesAreShownByName() {
        List<GwRows.Point> rows = new ArrayList<GwRows.Point>();
        rows.add(p(B0, "coreengine1#1", "stream.lag.server_to_core", GatewayMetricCatalog.TIMER, 30, 3, 20, 10.0, 15.0));
        rows.add(p(B0, "host#gw-test-1", "alert.stream_lag_ms", GatewayMetricCatalog.GAUGE, 4000, 2, 2000, null, null));
        rows.add(p(B0, "host#gw-test-2", "alert.stream_lag_ms", GatewayMetricCatalog.GAUGE, 6000, 2, 3000, null, null));
        rows.add(p(B1, "host#gw-test-1", "alert.stream_lag_ms", GatewayMetricCatalog.GAUGE, 0, 2, 0, null, null));
        List<SeriesBuilder.Line> ls = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("lag"), rows, BUCKETS, 60, "p95");
        SeriesBuilder.Line t = line(ls, "告警阈值");
        assertEquals("threshold", t.role);
        assertArrayEquals("the highest host; 0 (not checked) and none: no line", new Double[] { 3000.0, null, null }, t.data);
        assertEquals("the hosts' threshold rows are not a flow", 2, ls.size());
        rows.clear();
        rows.add(p(B0, "coreengine1#1", "stream.lag.server_to_core", GatewayMetricCatalog.TIMER, 30, 3, 20, 10.0, 15.0));
        assertNull("no host reports one: no threshold line", line(SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("lag"), rows, BUCKETS, 60, "p95"), "告警阈值"));
        assertEquals(1, GatewayMetricPanels.SYSTEM.get("host").refLines.size());
        assertEquals(90.0, GatewayMetricPanels.SYSTEM.get("jvm").refLines.get(0).value, 1e-9);

        java.util.Map<String, String> hostOf = new java.util.HashMap<String, String>();
        hostOf.put("coreengine1", "gw-test-1");
        assertEquals("CoreEngine1（gw-test-1）", com.liugh.service.impl.GatewayMetricsQueryServiceImpl.moduleLabel("coreengine1#1", hostOf));
        assertEquals("MultiSmppClient2（节点2）", com.liugh.service.impl.GatewayMetricsQueryServiceImpl.moduleLabel("multismppclient2#2", hostOf));
        assertEquals("CoreEngine1（旧）", com.liugh.service.impl.GatewayMetricsQueryServiceImpl.moduleLabel("coreengine1", hostOf));
        assertEquals("gw-test-2", com.liugh.service.impl.GatewayMetricsQueryServiceImpl.moduleLabel("host#gw-test-2", hostOf));
        rows.clear();
        rows.add(p(B0, "coreengine1", "jvm.thread.count", GatewayMetricCatalog.GAUGE, 200, 2, 110, null, null));
        rows.add(p(B0, "coreengine1#1", "jvm.thread.count", GatewayMetricCatalog.GAUGE, 160, 2, 90, null, null));
        List<SeriesBuilder.Line> rs = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("resource"), rows, BUCKETS, 60, "p95", null,
                k -> com.liugh.service.impl.GatewayMetricsQueryServiceImpl.moduleLabel(k, hostOf));
        assertTrue("the old format is marked", line(rs, "JVM线程 CoreEngine1（旧）").legacy);
        assertFalse(line(rs, "JVM线程 CoreEngine1（gw-test-1）").legacy);
    }

    @Test
    public void customWindowsAndTheComparisonWithEarlierDays() throws Exception {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMddHHmm");
        Date now = f.parse("202612091300");
        GatewayMetricsWindow w = GatewayMetricsWindow.of("202612091000-202612091300", now);
        assertTrue(w.custom);
        assertEquals("3 h, recent: minutes", "gw_metric_1m", w.metricTable);
        assertEquals("10:00 ... 12:59", 180, w.metricBuckets().size());
        assertEquals(f.parse("202612091000"), w.metricBuckets().get(0));
        assertEquals("gw_ssid_5m", w.ssidTable);
        assertEquals("3 h ten days ago: the minutes are gone (3 days), 5 minutes", "gw_metric_5m",
                GatewayMetricsWindow.of("202611291000-202611291300", now).metricTable);
        GatewayMetricsWindow days = GatewayMetricsWindow.of("202612010000-202612090000", now);
        assertEquals("8 days: hours", "gw_metric_1h", days.metricTable);
        assertEquals(GatewayMetricsTables.HOUR, days.metricGranularity);
        assertEquals(192, days.metricBuckets().size());
        GatewayMetricsWindow year = GatewayMetricsWindow.of("202601010000-202612090000", now);
        assertTrue("over 62 days: by day", year.metricByDay);
        assertEquals("gw_ssid_1d", year.ssidTable);

        GatewayMetricsWindow y = GatewayMetricsWindow.of("3h~1d", now);
        assertFalse(y.custom);
        assertEquals("yesterday's 3 hours", f.parse("202612081300"), y.to);
        assertEquals(GatewayMetricsWindow.of("3h", now).metricBuckets().size(), y.metricBuckets().size());
        assertEquals("a week before a custom window", f.parse("202612021000"),
                GatewayMetricsWindow.of("202612091000-202612091300~7d", now).from);
        assertEquals("not understood: 3h", "gw_metric_1m", GatewayMetricsWindow.of("202612091300-202612091000", now).metricTable);
        assertFalse(GatewayMetricsWindow.of("202612091300-202612091000", now).custom);
    }

    @Test
    public void ratiosAreOfTheirHiddenDenominators() {
        List<GwRows.Point> rows = new ArrayList<GwRows.Point>();
        rows.add(p(B0, "multismppserver1", "business.server.submit.received", GatewayMetricCatalog.COUNTER, 6000, 60, 0, null, null));
        rows.add(p(B0, "multismppserver1", "business.server.submit.rejected_before_redis", GatewayMetricCatalog.COUNTER, 60, 60, 0, null, null));
        rows.add(p(B1, "multismppserver1", "business.server.submit.rejected_before_redis", GatewayMetricCatalog.COUNTER, 60, 60, 0, null, null));
        rows.add(p(B0, "coreengine1", "stream.out.dr.write_fail", GatewayMetricCatalog.COUNTER, 6, 60, 0, null, null));
        rows.add(p(B0, "coreengine1", "stream.in.submit.read", GatewayMetricCatalog.COUNTER, 999, 60, 0, null, null));
        List<SeriesBuilder.Line> ls = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("failure"), rows, BUCKETS, 60, "p95");
        SeriesBuilder.Line rate = line(ls, "拒绝率");
        assertEquals(1, rate.yAxis);
        assertArrayEquals("1 % at B0; no denominator at B1", new Double[] { 1.0, null, null }, rate.data);
        assertNull("the denominators are not drawn", line(ls, "_received"));
        assertArrayEquals(new Double[] { 0.1, null, null }, line(ls, "Stream异常").data);
    }

    @Test
    public void gaugesAddEachModulesAverageOrMaxAndEachFlowIsALine() {
        List<GwRows.Point> rows = new ArrayList<GwRows.Point>();
        rows.add(p(B0, "coreengine1", "redis.stream.server_to_core.xlen", GatewayMetricCatalog.GAUGE, 300, 2, 200, null, null));
        rows.add(p(B0, "coreengine2", "redis.stream.server_to_core.xlen", GatewayMetricCatalog.GAUGE, 100, 2, 70, null, null));
        rows.add(p(B0, "multismppclient1", "redis.stream.core_to_client.xlen", GatewayMetricCatalog.GAUGE, 10, 2, 9, null, null));
        List<SeriesBuilder.Line> ls = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("backlog"), rows, BUCKETS, 60, "p95");
        assertEquals(2, ls.size());
        SeriesBuilder.Line s2c = line(ls, "Server→Core（MT）");
        assertNotNull(s2c);
        assertEquals("max of each module, summed", 270.0, s2c.data[0], 1e-9);
        assertEquals("server_to_core", s2c.key);
        GatewayMetricPanels.Panel resource = GatewayMetricPanels.SYSTEM.get("resource");
        rows.add(p(B0, "coreengine1", "jvm.thread.count", GatewayMetricCatalog.GAUGE, 200, 2, 110, null, null));
        rows.add(p(B0, "coreengine2", "jvm.thread.count", GatewayMetricCatalog.GAUGE, 160, 2, 90, null, null));
        List<SeriesBuilder.Line> rs = SeriesBuilder.build(resource, rows, BUCKETS, 60, "p95");
        assertNotNull("a line a module", line(rs, "JVM线程 coreengine1"));
        assertEquals("the module's average", 100.0, line(rs, "JVM线程 coreengine1").data[0], 1e-9);
        assertEquals("threads on the right axis", 1, line(rs, "JVM线程 coreengine1").yAxis);
        assertEquals("线程数", resource.unit2);
    }

    @Test
    public void timersMergeModulesAndTheStatIsChosen() {
        List<GwRows.Point> rows = new ArrayList<GwRows.Point>();
        rows.add(p(B0, "coreengine1", "stream.lag.server_to_core", GatewayMetricCatalog.TIMER, 30, 10, 20, 20.0, 8.0));
        rows.add(p(B0, "coreengine2", "stream.lag.server_to_core", GatewayMetricCatalog.TIMER, 90, 10, 50, 40.0, 12.0));
        GatewayMetricPanels.Panel lag = GatewayMetricPanels.SYSTEM.get("lag");
        assertEquals(12.0, SeriesBuilder.build(lag, rows, BUCKETS, 60, "p95").get(0).data[0], 1e-9);
        assertEquals("count weighted", 6.0, SeriesBuilder.build(lag, rows, BUCKETS, 60, "avg").get(0).data[0], 1e-9);
        assertEquals(3.0, SeriesBuilder.build(lag, rows, BUCKETS, 60, "p50").get(0).data[0], 1e-9);
        assertEquals(50.0, SeriesBuilder.build(lag, rows, BUCKETS, 60, "max").get(0).data[0], 1e-9);
        List<SeriesBuilder.Line> e2e = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("e2e"),
                Arrays.asList(p(B1, "multismppclient1", "e2e.submit", GatewayMetricCatalog.TIMER, 50, 10, 9, 40.0, 7.0)), BUCKETS, 60, "p99");
        assertEquals("fixed stats of the e2e panel", 5.0, line(e2e, "MT avg").data[1], 1e-9);
        assertEquals(7.0, line(e2e, "MT p95").data[1], 1e-9);
    }

    @Test
    public void vendorPanelsKeepTheTopChannelsAndNoBinds() {
        GatewayMetricPanels.Panel rtt = GatewayMetricPanels.SYSTEM.get("vendorRtt");
        List<GwRows.Point> rows = new ArrayList<GwRows.Point>();
        for (int c = 1; c <= 12; c++) {
            rows.add(p(B0, "multismppclient1", "client.vendor.submit_rtt." + c, GatewayMetricCatalog.TIMER, c * 10, c, 1, 1.0, 1.0));
        }
        rows.add(p(B0, "multismppclient1", "client.vendor.submit_rtt.99.bind1", GatewayMetricCatalog.TIMER, 1, 1000, 1, 1.0, 1.0));
        List<SeriesBuilder.Line> ls = SeriesBuilder.build(rtt, rows, BUCKETS, 60, "p95");
        assertEquals(10, ls.size());
        assertEquals("most samples first", "12", ls.get(0).key);
        for (SeriesBuilder.Line l : ls) {
            assertFalse(l.key.contains("."));
        }
        GatewayMetricPanels.Panel consumer = GatewayMetricPanels.SYSTEM.get("consumer");
        assertNull("gauges of the pools are not consumer timers", consumer.curves.get(0).keyOf("consumer.mt.pool.queued"));
        assertEquals("mt", consumer.curves.get(0).keyOf("consumer.mt"));
    }

    @Test
    public void ssidPanelsSumActionsAndRatios() {
        List<GwRows.SsidPoint> rows = new ArrayList<GwRows.SsidPoint>();
        rows.add(sp(B0, "outsubmit", "smpp_sent", 900));
        rows.add(sp(B0, "outsubmit", "http_sent", 100));
        rows.add(sp(B0, "indr", "received", 950));
        rows.add(sp(B1, "indr", "received", 10));
        List<SeriesBuilder.Line> ls = SeriesBuilder.buildSsid(GatewayMetricPanels.CHANNEL.get("drReturn"), rows, BUCKETS, 300, false);
        assertArrayEquals(new Double[] { 950.0, 10.0, null }, line(ls, "收到DR").data);
        assertArrayEquals("DR received / MT sent", new Double[] { 95.0, null, null }, line(ls, "DR回收比").data);
        assertNull(line(ls, "_sent"));
        List<SeriesBuilder.Line> funnel = SeriesBuilder.buildSsid(GatewayMetricPanels.CHANNEL.get("funnel"), rows, BUCKETS, 300, true);
        assertEquals("1000 messages in 300 s, 4 decimals", 3.3333, line(funnel, "发给供应商").data[0], 1e-9);
        rows.clear();
        rows.add(sp(B0, "insubmit", "received", 1));
        assertEquals("1 message in 5 minutes is not 0", 0.0033,
                line(SeriesBuilder.buildSsid(GatewayMetricPanels.CUSTOMER.get("funnel"), rows, BUCKETS, 300, true), "收到").data[0], 1e-9);
    }

    /** docs/DR结果监控设计.md: the DR result panels and the table of the customers / channels */
    @Test
    public void drResultPanelsAndTable() {
        List<GwRows.Point> rows = new ArrayList<GwRows.Point>();
        int C = GatewayMetricCatalog.COUNTER;
        rows.add(p(B0, "coreengine1", "business.core.outdr.success", C, 90, 60, 0, null, null));
        rows.add(p(B0, "coreengine1", "business.core.outdr.fail", C, 10, 60, 0, null, null));
        rows.add(p(B0, "multismppmqm1", "business.core.outdr.expiry_delivered", C, 25, 60, 0, null, null));
        rows.add(p(B0, "coreengine1", "business.core.indr.success", C, 80, 60, 0, null, null));
        rows.add(p(B0, "coreengine1", "business.core.indr.fail", C, 20, 60, 0, null, null));
        rows.add(p(B0, "coreengine1", "business.core.indr.expected", C, 200, 60, 0, null, null));
        List<SeriesBuilder.Line> cu = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("drCustomer"), rows, BUCKETS, 60, "p95");
        assertArrayEquals("success / (success + fail)", new Double[] { 90.0, null, null }, line(cu, "成功率").data);
        assertEquals("made at the expiry / (success + fail + made)", 20.0, line(cu, "补发占比").data[0], 1e-9);
        assertNull("the denominators are not drawn", line(cu, "_done"));
        List<SeriesBuilder.Line> ch = SeriesBuilder.build(GatewayMetricPanels.SYSTEM.get("drChannel"), rows, BUCKETS, 60, "p95");
        assertEquals(80.0, line(ch, "成功率").data[0], 1e-9);
        assertEquals("(success + fail) / expected", 50.0, line(ch, "回收率").data[0], 1e-9);

        List<GwRows.SsidPoint> s = new ArrayList<GwRows.SsidPoint>();
        s.add(sp(B0, "indr", "success", 70));
        s.add(sp(B0, "indr", "fail", 30));
        s.add(sp(B0, "indr", "expected", 120));
        List<SeriesBuilder.Line> sl = SeriesBuilder.buildSsid(GatewayMetricPanels.CHANNEL.get("drResult"), s, BUCKETS, 300, false);
        assertEquals(70.0, line(sl, "成功率").data[0], 1e-9);
        assertEquals(83.3, line(sl, "回收率").data[0], 0.05);
        assertNotNull(GatewayMetricPanels.CUSTOMER.get("drResult"));

        // the table: channel never came = none - late; customer none = made at the expiry + given up
        List<GwRows.SsidPoint> t = new ArrayList<GwRows.SsidPoint>();
        t.add(tp(81, "success", 90));
        t.add(tp(81, "fail", 10));
        t.add(tp(81, "expected", 120));
        t.add(tp(81, "none", 15));
        t.add(tp(81, "late", 5));
        t.add(tp(82, "success", 50));
        t.add(tp(82, "none", 40));
        java.util.Map<String, Object> ch2 = com.liugh.service.impl.GatewayMetricsQueryServiceImpl.drRows(true, t, B0, B1);
        @SuppressWarnings("unchecked")
        List<java.util.Map<String, Object>> rs = (List<java.util.Map<String, Object>>) ch2.get("rows");
        assertEquals("sorted by never came: 82 (40) first", 82, rs.get(0).get("ssid"));
        java.util.Map<String, Object> r81 = rs.get(1);
        assertEquals(10L, r81.get("none"));
        assertEquals(90.0, r81.get("successRate"));
        assertEquals(83.3, (Double) r81.get("returnRate"), 0.05);
        assertNull("no expected: no return rate", rs.get(0).get("returnRate"));
        t.clear();
        t.add(tp(1001, "success", 8));
        t.add(tp(1001, "expiry_delivered", 3));
        t.add(tp(1001, "expiry_expired", 1));
        t.add(tp(1001, "give_up", 2));
        t.add(tp(1001, "no_request", 7));
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> c1 = ((List<java.util.Map<String, Object>>) com.liugh.service.impl.GatewayMetricsQueryServiceImpl
                .drRows(false, t, B0, B1).get("rows")).get(0);
        assertEquals(4L, c1.get("expiry"));
        assertEquals(6L, c1.get("none"));
        assertEquals(7L, c1.get("noRequest"));
        assertEquals("the expiry DRs are not in the success rate", 100.0, c1.get("successRate"));
    }

    static GwRows.SsidPoint tp(int ssid, String action, long cnt) {
        GwRows.SsidPoint r = sp(null, "x", action, cnt);
        r.ssid = ssid;
        return r;
    }

    static GwRows.SsidPoint sp(Date b, String stage, String action, long cnt) {
        GwRows.SsidPoint r = new GwRows.SsidPoint();
        r.bucket = b;
        r.stage = stage;
        r.action = action;
        r.cnt = cnt;
        return r;
    }

    @Test
    public void periodsAndBuckets() {
        assertEquals("gw_metric_1m", GatewayMetricsPeriod.of("3h").metricTable);
        assertEquals("gw_metric_5m", GatewayMetricsPeriod.of("24h").metricTable);
        assertTrue(GatewayMetricsPeriod.of("y").metricByDay);
        assertEquals("gw_ssid_1d", GatewayMetricsPeriod.of("m").ssidTable);
        assertEquals("unknown: 3h", GatewayMetricsPeriod.H3, GatewayMetricsPeriod.of("x"));
        Date now = new Date();
        assertEquals("3 h of minutes, both ends", 181, GatewayMetricsPeriod.buckets(now, 3 * GatewayMetricsTables.HOUR, GatewayMetricsTables.MINUTE).size());
        List<Date> days = GatewayMetricsPeriod.buckets(now, 7 * GatewayMetricsTables.DAY, GatewayMetricsTables.DAY);
        assertEquals(8, days.size());
        Calendar c = Calendar.getInstance();
        c.setTime(days.get(3));
        assertEquals("local midnight", 0, c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE));
        assertEquals("yy-MM-dd HH:mm", 14, GatewayMetricsPeriod.labels(Arrays.asList(B0), GatewayMetricsTables.MINUTE).get(0).length());
        assertEquals(GatewayMetricsTables.floor(B1, GatewayMetricsTables.MINUTE), B1);
        Date t = new Date(B0.getTime() + 299_999);
        Date five = GatewayMetricsTables.floor(t, GatewayMetricsTables.FIVE);
        assertTrue("the five minutes holding t", !five.after(t) && t.getTime() - five.getTime() < GatewayMetricsTables.FIVE);
        assertEquals(0, five.getTime() % GatewayMetricsTables.MINUTE);
    }

    @Test
    public void everyGatewayHostHasItsOwnSecret() {
        // as Spring reads gw.metrics.agents=a2p-gw-1:k1, a2p-gw-2:k2,\ (newline) a2p-gw-3:k3
        GatewayMetricsSettings s = new GatewayMetricsSettings(true, "a2p-gw-1:k1, a2p-gw-2:k2,a2p-gw-3:k3", "default", 64);
        assertArrayEquals("k1".getBytes(StandardCharsets.UTF_8), s.secretOf("a2p-gw-1"));
        assertArrayEquals("k2".getBytes(StandardCharsets.UTF_8), s.secretOf("a2p-gw-2"));
        assertArrayEquals("k3".getBytes(StandardCharsets.UTF_8), s.secretOf("a2p-gw-3"));
        assertNull(s.secretOf("a2p-gw-4"));
        assertEquals("the hosts that should send", Arrays.asList("a2p-gw-1", "a2p-gw-2", "a2p-gw-3"), new ArrayList<String>(s.hosts()));
        assertTrue(s.roleAllowed(1) && s.roleAllowed(5) && !s.roleAllowed(0) && !s.roleAllowed(null));
        assertEquals(400, s.keepDays("gw_metric_1h"));
    }
}
