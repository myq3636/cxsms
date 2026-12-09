package com.liugh.service.gwmetrics;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.liugh.entity.gwmetrics.GwRows;

/**
 * One batch of gw-metrics-agent (its JSON, docs of the agent Decisions 5) turned into the rows to write, without the
 * database (Decisions 4 of the chart design): the windows, their kept system metrics added up by (module, metric,
 * minute), the counts by ssid converted to messages and added up by (stage, ssid, action, five minutes), the alerts,
 * the gaps and the heartbeat. Only the windows Portal did not have yet are added (forNew).
 */
public final class IngestRows {
    public static final long MINUTE = 60000L;
    public static final long FIVE_MINUTES = 300000L;

    /** one window as sent, kept until the dedupe says whether it is new */
    static final class Window {
        final GwRows.WindowKey key;
        final String module;
        final int window;
        final JSONObject json;

        Window(GwRows.WindowKey key, String module, int window, JSONObject json) {
            this.key = key;
            this.module = module;
            this.window = window;
            this.json = json;
        }
    }

    final List<Window> windows = new ArrayList<Window>();
    final List<GwRows.Alert> alerts = new ArrayList<GwRows.Alert>();
    final List<GwRows.Gap> gaps = new ArrayList<GwRows.Gap>();
    GwRows.Agent agent;
    int badWindows;

    public static IngestRows parse(JSONObject root, String host, Date now) {
        IngestRows r = new IngestRows();
        JSONArray ws = root.getJSONArray("windows");
        if (ws != null) {
            for (int i = 0; i < ws.size(); i++) {
                JSONObject w = ws.getJSONObject(i);
                String module = w == null ? null : w.getString("module");
                long ts = w == null ? 0 : w.getLongValue("ts");
                if (module == null || module.isEmpty() || ts <= 0) {
                    r.badWindows++;
                    continue;
                }
                String node = w.getString("node") == null ? "0" : w.getString("node");
                String m = "0".equals(node) ? module : module + "#" + node;
                r.windows.add(new Window(new GwRows.WindowKey(module, node, ts), m, w.getIntValue("window"), w));
            }
        }
        JSONArray as = root.getJSONArray("alerts");
        if (as != null) {
            for (int i = 0; i < as.size(); i++) {
                JSONObject a = as.getJSONObject(i);
                if (a == null || a.getString("module") == null || a.getLongValue("ts") <= 0) {
                    continue;
                }
                GwRows.Alert al = new GwRows.Alert();
                al.ts = a.getLongValue("ts");
                al.module = a.getString("module");
                al.alert = cut(a.getString("alert") == null ? "" : a.getString("alert"), 32);
                al.metric = cut(a.getString("metric") == null ? "" : a.getString("metric"), 160);
                al.value = a.getDouble("value");
                al.threshold = a.getDouble("threshold");
                al.raw = cut(a.toJSONString(), 1000);
                r.alerts.add(al);
            }
        }
        JSONObject hb = root.getJSONObject("heartbeat");
        if (hb != null) {
            JSONArray gs = hb.getJSONArray("gaps");
            if (gs != null) {
                for (int i = 0; i < gs.size(); i++) {
                    JSONObject g = gs.getJSONObject(i);
                    if (g == null || g.getString("file") == null) {
                        continue;
                    }
                    GwRows.Gap gap = new GwRows.Gap();
                    gap.file = cut(g.getString("file"), 128);
                    gap.module = cut(g.getString("module"), 64);
                    gap.gapFrom = g.getLongValue("from");
                    gap.gapTo = g.getLongValue("to");
                    gap.reason = cut(g.getString("reason"), 200);
                    r.gaps.add(gap);
                }
            }
            GwRows.Agent ag = new GwRows.Agent();
            ag.host = host;
            ag.lastSeen = now;
            ag.version = cut(root.getString("agentVersion"), 32);
            long lag = 0;
            JSONArray files = hb.getJSONArray("files");
            if (files != null) {
                for (int i = 0; i < files.size(); i++) {
                    long l = files.getJSONObject(i).getLongValue("lagBytes");
                    if (l > 0) {
                        lag += l;
                    }
                }
            }
            ag.lagBytes = lag;
            ag.outboxWindows = hb.getIntValue("outboxWindows");
            ag.retrying = hb.getBooleanValue("retrying");
            ag.lastError = cut(hb.getString("lastError"), 500);
            ag.skippedKvLines = hb.getLongValue("skippedKvLines");
            ag.badLines = hb.getLongValue("badLines");
            ag.heartbeat = hb.toJSONString();
            r.agent = ag;
        }
        return r;
    }

    /** the distinct windows of the batch (parts of one window sent as two entries are one) */
    public List<GwRows.WindowKey> windowKeys() {
        Set<GwRows.WindowKey> out = new java.util.LinkedHashSet<GwRows.WindowKey>();
        for (Window w : windows) {
            out.add(w.key);
        }
        return new ArrayList<GwRows.WindowKey>(out);
    }

    public int windowCount() {
        return windowKeys().size();
    }

    public List<GwRows.Alert> alerts() {
        return alerts;
    }

    public List<GwRows.Gap> gaps() {
        return gaps;
    }

    public GwRows.Agent agent() {
        return agent;
    }

    /** the rows of the windows that are new, in primary key order */
    public Accumulated forNew(Set<String> newKeys) {
        Map<String, GwRows.Metric> metrics = new LinkedHashMap<String, GwRows.Metric>();
        Map<String, GwRows.Ssid> ssids = new LinkedHashMap<String, GwRows.Ssid>();
        Set<Date> metricBuckets = new TreeSet<Date>();
        Set<Date> ssidBuckets = new TreeSet<Date>();
        Set<String> taken = new HashSet<String>();
        for (Window w : windows) {
            if (!newKeys.contains(w.key.key())) {
                continue;
            }
            taken.add(w.key.key());
            Date minute = new Date(floor(w.key.ts, MINUTE));
            Date five = new Date(floor(w.key.ts, FIVE_MINUTES));
            boolean anyMetric = false;
            JSONObject tps = w.json.getJSONObject("tps");
            if (tps != null) {
                for (Map.Entry<String, Object> e : tps.entrySet()) {
                    if (!GatewayMetricCatalog.keep(GatewayMetricCatalog.COUNTER, e.getKey())) {
                        continue;
                    }
                    double v = number(e.getValue());
                    GwRows.Metric m = metric(metrics, minute, w.module, e.getKey(), GatewayMetricCatalog.COUNTER);
                    m.vSum += v * w.window;
                    m.vN += w.window;
                    m.vMax = Math.max(m.vMax, v);
                    anyMetric = true;
                }
            }
            JSONObject gauge = w.json.getJSONObject("gauge");
            if (gauge != null) {
                for (Map.Entry<String, Object> e : gauge.entrySet()) {
                    if (!GatewayMetricCatalog.keep(GatewayMetricCatalog.GAUGE, e.getKey())) {
                        continue;
                    }
                    double v = number(e.getValue());
                    GwRows.Metric m = metric(metrics, minute, w.module, e.getKey(), GatewayMetricCatalog.GAUGE);
                    m.vMax = m.vN == 0 ? v : Math.max(m.vMax, v);
                    m.vSum += v;
                    m.vN++;
                    anyMetric = true;
                }
            }
            JSONObject timer = w.json.getJSONObject("timer");
            if (timer != null) {
                for (Map.Entry<String, Object> e : timer.entrySet()) {
                    if (!(e.getValue() instanceof JSONObject) || !GatewayMetricCatalog.keep(GatewayMetricCatalog.TIMER, e.getKey())) {
                        continue;
                    }
                    JSONObject t = (JSONObject) e.getValue();
                    long count = t.getLongValue("count");
                    if (count <= 0) {
                        continue;
                    }
                    GwRows.Metric m = metric(metrics, minute, w.module, e.getKey(), GatewayMetricCatalog.TIMER);
                    m.vSum += t.getDoubleValue("avg") * count;
                    m.vN += count;
                    m.vMax = Math.max(m.vMax, t.getDoubleValue("max"));
                    m.p50Sum = (m.p50Sum == null ? 0 : m.p50Sum) + t.getDoubleValue("p50") * count;
                    m.p95 = m.p95 == null ? t.getDoubleValue("p95") : Math.max(m.p95, t.getDoubleValue("p95"));
                    m.p99 = m.p99 == null ? t.getDoubleValue("p99") : Math.max(m.p99, t.getDoubleValue("p99"));
                    anyMetric = true;
                }
            }
            if (anyMetric) {
                metricBuckets.add(minute);
            }
            JSONObject ssid = w.json.getJSONObject("ssid");
            if (ssid != null) {
                for (Map.Entry<String, Object> e : ssid.entrySet()) {
                    // ssid.{ssid}.{stage}.{action}; per second x window, rounded: exact messages for windows <= 100 s
                    String[] p = e.getKey().split("\\.", 4);
                    if (p.length != 4 || !"ssid".equals(p[0])) {
                        continue;
                    }
                    int id;
                    try {
                        id = Integer.parseInt(p[1]);
                    } catch (NumberFormatException ex) {
                        continue;
                    }
                    long n = Math.round(number(e.getValue()) * w.window);
                    if (n <= 0) {
                        continue;
                    }
                    String k = p[2] + "|" + id + "|" + p[3] + "|" + five.getTime();
                    GwRows.Ssid s = ssids.get(k);
                    if (s == null) {
                        s = new GwRows.Ssid(five, cut(p[2], 16), id, cut(p[3], 48));
                        ssids.put(k, s);
                    }
                    s.cnt += n;
                    ssidBuckets.add(five);
                }
            }
        }
        Accumulated a = new Accumulated();
        a.taken = taken.size();
        a.metrics = new ArrayList<GwRows.Metric>(metrics.values());
        a.metrics.sort(Comparator.comparing(GwRows.Metric::sortKey));
        a.ssids = new ArrayList<GwRows.Ssid>(ssids.values());
        a.ssids.sort(Comparator.comparing(GwRows.Ssid::sortKey));
        a.metricBuckets = metricBuckets;
        a.ssidBuckets = ssidBuckets;
        return a;
    }

    /** what forNew gives */
    public static final class Accumulated {
        public int taken;
        public List<GwRows.Metric> metrics;
        public List<GwRows.Ssid> ssids;
        public Collection<Date> metricBuckets;
        public Collection<Date> ssidBuckets;
    }

    private static GwRows.Metric metric(Map<String, GwRows.Metric> m, Date minute, String module, String name, int kind) {
        String k = name + "|" + module + "|" + minute.getTime();
        GwRows.Metric r = m.get(k);
        if (r == null) {
            r = new GwRows.Metric(minute, cut(module, 64), cut(name, 160), kind);
            m.put(k, r);
        }
        return r;
    }

    /** the bucket a window belongs to: its ts is the end of the window, so ts - 1 ms */
    static long floor(long ts, long size) {
        return ((ts - 1) / size) * size;
    }

    private static double number(Object o) {
        if (o instanceof Number) {
            return ((Number) o).doubleValue();
        }
        try {
            return o == null ? 0 : Double.parseDouble(o.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
