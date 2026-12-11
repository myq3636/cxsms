package com.liugh.service.impl;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.liugh.entity.gwmetrics.GwRows;
import com.liugh.mapper.GwMetricQueryMapper;
import com.liugh.service.IGatewayMetricsQueryService;
import com.liugh.service.gwmetrics.GatewayMetricCatalog;
import com.liugh.service.gwmetrics.GatewayMetricPanels;
import com.liugh.service.gwmetrics.GatewayMetricsPeriod;
import com.liugh.service.gwmetrics.GatewayMetricsSettings;
import com.liugh.service.gwmetrics.GatewayMetricsWindow;
import com.liugh.service.gwmetrics.GatewayMetricsTables;
import com.liugh.service.gwmetrics.SeriesBuilder;

/**
 * The queries of the two pages (Decisions 8, Surface): the rows of a panel's metrics in the period's table, made into
 * lines by SeriesBuilder. Modules are filtered by type (the prefix of their name) or by name.
 */
@Service
public class GatewayMetricsQueryServiceImpl implements IGatewayMetricsQueryService {
    static final long WINDOW_MS = 30_000L;
    static final long AGENT_LOST_MS = 60_000L;

    /** moduleType -> the prefixes of the module names (lower case, as the gateway writes them) */
    static final Map<String, List<String>> TYPES;
    static {
        Map<String, List<String>> m = new LinkedHashMap<String, List<String>>();
        m.put("server", Arrays.asList("multismppserver", "sslsmppserver", "commonhttpserver", "peeringtcp2server"));
        m.put("core", Arrays.asList("coreengine"));
        m.put("client", Arrays.asList("multismppclient"));
        m.put("httpclient", Arrays.asList("commonhttpclient"));
        m.put("mqm", Arrays.asList("msgqueuemonitor"));
        TYPES = Collections.unmodifiableMap(m);
    }

    @Autowired
    private GwMetricQueryMapper query;
    @Autowired
    private GatewayMetricsSettings settings;

    @Override
    public Map<String, Object> series(String panelId, String period, String moduleType, String module, String rssid, String stat) {
        GatewayMetricPanels.Panel panel = panel(panelId);
        GatewayMetricsWindow p = GatewayMetricsWindow.of(period, new Date());
        List<Date> buckets = p.metricBuckets();
        List<GwRows.Point> rows = points(panel, p, buckets, moduleType, module, rssid);
        boolean[] reported = reported(p, buckets, moduleType, module);
        List<SeriesBuilder.Line> lines = SeriesBuilder.build(panel, rows, buckets, p.metricGranularity / 1000.0, stat, reported,
                moduleNamer());
        Map<String, Object> out = head(panel.id, panel.title, panel.unit, panel.unit2, p, buckets, p.metricGranularity);
        out.put("series", lines(lines));
        List<Map<String, Object>> refs = new ArrayList<Map<String, Object>>();
        for (GatewayMetricPanels.RefLine r : panel.refLines) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("name", r.label);
            m.put("value", r.value);
            m.put("yAxis", r.yAxis);
            refs.add(m);
        }
        out.put("refLines", refs);
        out.put("alerts", alertMarks(p, buckets, moduleType, module));
        return out;
    }

    @Override
    public Map<String, Object> detail(String panelId, String time, String period, String stat) {
        GatewayMetricPanels.Panel panel = panel(panelId);
        GatewayMetricsWindow p = GatewayMetricsWindow.of(period, new Date());
        Date bucket = GatewayMetricsTables.floor(GatewayMetricsPeriod.parseTime(time), p.metricGranularity);
        List<Date> one = Collections.singletonList(bucket);
        List<GwRows.Point> rows = points(panel, p, one, null, null, null);
        Map<String, List<GwRows.Point>> byModule = new TreeMap<String, List<GwRows.Point>>();
        for (GwRows.Point r : rows) {
            List<GwRows.Point> l = byModule.get(r.module);
            if (l == null) {
                l = new ArrayList<GwRows.Point>();
                byModule.put(r.module, l);
            }
            l.add(r);
        }
        List<Map<String, Object>> table = new ArrayList<Map<String, Object>>();
        Set<String> columns = new LinkedHashSet<String>();
        Function<String, String> name = moduleNamer();
        for (Map.Entry<String, List<GwRows.Point>> e : byModule.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("module", name.apply(e.getKey()));
            for (SeriesBuilder.Line l : SeriesBuilder.build(panel, e.getValue(), one, p.metricGranularity / 1000.0, stat)) {
                if (l.data[0] != null) {
                    row.put(l.name, l.data[0]);
                    columns.add(l.name);
                }
            }
            table.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("panel", panel.id);
        out.put("title", panel.title);
        out.put("unit", panel.unit);
        out.put("time", GatewayMetricsPeriod.labels(one, p.metricGranularity).get(0));
        out.put("columns", new ArrayList<String>(columns));
        out.put("rows", table);
        return out;
    }

    @Override
    public Map<String, Object> overview() {
        String cluster = settings.getCluster();
        long now = System.currentTimeMillis();
        Map<String, GwRows.AgentRow> hostOf = new HashMap<String, GwRows.AgentRow>();
        List<Map<String, Object>> agents = new ArrayList<Map<String, Object>>();
        Map<String, Map<String, Object>> hostStats = hostStats(cluster, now);
        Set<String> expected = new java.util.TreeSet<String>(settings.hosts());
        for (GwRows.AgentRow a : query.selectAgents(cluster)) {
            expected.remove(a.host);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("host", a.host);
            m.put("never", false);
            m.put("lastSeen", a.lastSeen == null ? 0 : a.lastSeen.getTime());
            m.put("lost", a.lastSeen == null || now - a.lastSeen.getTime() > AGENT_LOST_MS);
            m.put("version", a.version);
            m.put("lagBytes", a.lagBytes);
            m.put("outboxWindows", a.outboxWindows);
            m.put("retrying", a.retrying);
            m.put("lastError", a.lastError);
            m.put("stats", hostStats.get(a.host));
            agents.add(m);
            for (String module : modulesOfHeartbeat(a.heartbeat)) {
                hostOf.put(module, a);
            }
        }
        // configured in gw.metrics.agents, nothing ever received: no agent on that machine, or it cannot reach Portal
        for (String h : expected) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("host", h);
            m.put("never", true);
            m.put("lastSeen", 0);
            m.put("lost", true);
            agents.add(m);
        }
        // the latest whole minute of each module
        Date minute = GatewayMetricsTables.floor(new Date(now - GatewayMetricsTables.MINUTE), GatewayMetricsTables.MINUTE);
        // plain ArrayLists: MyBatis's OGNL calls size() on them (not allowed on Arrays$ArrayList from Java 9 on)
        List<String> names = new ArrayList<String>(Arrays.asList("e2e.submit"));
        List<String> likes = new ArrayList<String>(Arrays.asList("business.%", like("redis.stream."), like("stream.lag."),
                like("client.vendor.submit_rtt.")));
        List<GwRows.Point> latest = query.selectPoints("gw_metric_1m", cluster, minute, GatewayMetricsTables.end(minute, GatewayMetricsTables.MINUTE),
                names, likes, null, null, false);
        Map<String, Map<String, Double>> vals = new HashMap<String, Map<String, Double>>();
        for (GwRows.Point r : latest) {
            String k = overviewColumn(r.kind, r.metric);
            if (k == null || (r.kind == GatewayMetricCatalog.TIMER && r.p95 == null)) {
                continue;
            }
            Map<String, Double> v = vals.get(r.module);
            if (v == null) {
                v = new HashMap<String, Double>();
                vals.put(r.module, v);
            }
            if (r.kind == GatewayMetricCatalog.COUNTER) {
                v.merge(k, r.s / 60.0, Double::sum);
                v.merge(k.replace("Tps", "Min"), r.s, Double::sum);   // the messages of the minute
            } else if (r.kind == GatewayMetricCatalog.GAUGE) {
                v.merge(k, r.mx, Double::sum);
            } else {
                v.merge(k, r.p95, Math::max);
            }
        }
        // the columns each module had in the last 7 days: an online module without them in the minute was idle
        Map<String, Set<String>> applies = new HashMap<String, Set<String>>();
        for (GwRows.Point r : query.selectSeenMetrics("gw_metric_1h", cluster, new Date(now - 7 * GatewayMetricsTables.DAY),
                new Date(now + GatewayMetricsTables.HOUR), names, likes)) {
            String k = overviewColumn(r.kind, r.metric);
            if (k != null) {
                applies.computeIfAbsent(r.module, x -> new HashSet<String>()).add(k);
            }
        }
        List<Map<String, Object>> modules = new ArrayList<Map<String, Object>>();
        Map<String, String> hostNames = new HashMap<String, String>();
        for (Map.Entry<String, GwRows.AgentRow> e : hostOf.entrySet()) {
            hostNames.put(e.getKey(), e.getValue().host);
        }
        for (GwRows.LastWindow w : query.selectLastWindows(cluster, new Date(now - GatewayMetricsTables.DAY))) {
            if (GatewayMetricPanels.HOST_MODULE.equals(w.module)) {
                continue;   // the agents' own windows: shown with the agents
            }
            String module = "0".equals(w.node) ? w.module : w.module + "#" + w.node;
            GwRows.AgentRow a = hostOf.get(w.module);
            long age = now - w.ts;
            boolean lost = a != null && (a.lastSeen == null || now - a.lastSeen.getTime() > AGENT_LOST_MS);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("module", module);
            m.put("label", moduleLabel(module, hostNames));
            m.put("host", a == null ? "" : a.host);
            m.put("ageSec", age / 1000);
            String status = lost ? "agent_lost" : age <= 2 * WINDOW_MS ? "ok" : age <= 3 * WINDOW_MS ? "late" : "offline";
            m.put("status", status);
            m.put("lastTime", w.ts);
            Map<String, Double> v = vals.get(module);
            Set<String> has = applies.containsKey(module) ? applies.get(module) : Collections.<String>emptySet();
            // idle: the timers that apply but had no sample in the minute (the page shows "无样本", not "-")
            List<String> idle = new ArrayList<String>();
            for (String k : OVERVIEW_COLUMNS) {
                Double d = v == null ? null : v.get(k);
                if (d == null && "ok".equals(status) && has.contains(k)) {
                    if (k.endsWith("Tps")) {
                        d = 0.0;    // a counter left out because it was 0
                    } else if (k.endsWith("P95")) {
                        idle.add(k);
                    }
                }
                m.put(k, d == null ? null : Math.round(d * 100.0) / 100.0);
            }
            m.put("idle", idle);
            // the same counters per minute (the page's unit 条/分钟)
            for (String k : new String[] { "inMin", "outMin", "drMin" }) {
                Double d = v == null ? null : v.get(k);
                if (d == null && m.get(k.replace("Min", "Tps")) != null) {
                    d = 0.0;
                }
                m.put(k, d == null ? null : (double) Math.round(d));
            }
            modules.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("now", now);
        out.put("agents", agents);
        out.put("modules", modules);
        return out;
    }

    @Override
    public Map<String, Object> alerts(String period, String moduleType, String module) {
        GatewayMetricsWindow p = GatewayMetricsWindow.of(period, new Date());
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        for (GwRows.AlertRow a : query.selectAlerts(settings.getCluster(), p.from.getTime(), p.to.getTime() + 1, modulePrefixes(moduleType),
                blankToNull(module), 500)) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("ts", a.ts);
            m.put("module", a.module);
            m.put("alert", a.alert);
            m.put("metric", a.metric);
            m.put("value", a.value);
            m.put("threshold", a.threshold);
            m.put("host", a.host);
            list.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("alerts", list);
        return out;
    }

    @Override
    public Map<String, Object> modules() {
        Map<String, List<String>> byType = new LinkedHashMap<String, List<String>>();
        List<String> all = new ArrayList<String>();
        Map<String, String> labels = new LinkedHashMap<String, String>();
        Function<String, String> name = moduleNamer();
        for (GwRows.LastWindow w : query.selectLastWindows(settings.getCluster(), new Date(System.currentTimeMillis() - 7 * GatewayMetricsTables.DAY))) {
            if (GatewayMetricPanels.HOST_MODULE.equals(w.module)) {
                continue;
            }
            String module = "0".equals(w.node) ? w.module : w.module + "#" + w.node;
            all.add(module);
            labels.put(module, name.apply(module));
            String type = typeOf(w.module);
            List<String> l = byType.get(type);
            if (l == null) {
                l = new ArrayList<String>();
                byType.put(type, l);
            }
            l.add(module);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("modules", all);
        out.put("labels", labels);
        out.put("types", byType);
        return out;
    }

    @Override
    public Map<String, Object> ssidSeries(String view, String panelId, Integer ssid, String period, String unit) {
        Map<String, GatewayMetricPanels.SsidPanel> panels = "channel".equals(view) ? GatewayMetricPanels.CHANNEL : GatewayMetricPanels.CUSTOMER;
        GatewayMetricPanels.SsidPanel panel = panels.get(panelId);
        if (panel == null) {
            throw new IllegalArgumentException("no such panel: " + panelId);
        }
        GatewayMetricsWindow p = GatewayMetricsWindow.of(period, new Date());
        List<Date> buckets = p.ssidBuckets();
        Date from = buckets.get(0), to = GatewayMetricsTables.end(buckets.get(buckets.size() - 1), p.ssidGranularity);
        List<GwRows.SsidPoint> rows = query.selectSsidPoints(p.ssidTable, settings.getCluster(), from, to, panel.stages(), ssid, false);
        boolean tps = "tps".equals(unit);
        Map<String, Object> out = head(panel.id, panel.title, tps ? "条/秒" : "条", panel.unit2, p, buckets, p.ssidGranularity);
        out.put("series", lines(SeriesBuilder.buildSsid(panel, rows, buckets, p.ssidGranularity / 1000.0, tps)));
        out.put("ssid", ssid);
        return out;
    }

    @Override
    public Map<String, Object> ssidTop(String view, String stage, String actions, String period, int n, String unit) {
        GatewayMetricsWindow p = GatewayMetricsWindow.of(period, new Date());
        List<Date> buckets = p.ssidBuckets();
        Date from = buckets.get(0), to = GatewayMetricsTables.end(buckets.get(buckets.size() - 1), p.ssidGranularity);
        List<String> acts = new ArrayList<String>();
        for (String a : (actions == null ? "" : actions).split(",")) {
            if (!a.trim().isEmpty()) {
                acts.add(a.trim());
            }
        }
        if (acts.isEmpty() || stage == null || stage.trim().isEmpty()) {
            throw new IllegalArgumentException("stage and action are needed");
        }
        int top = Math.max(1, Math.min(50, n));
        List<GwRows.Total> totals = query.selectSsidTop(p.ssidTable, settings.getCluster(), from, to, stage, acts, top);
        List<Integer> ssids = new ArrayList<Integer>();
        List<Map<String, Object>> total = new ArrayList<Map<String, Object>>();
        for (GwRows.Total t : totals) {
            ssids.add(Integer.valueOf(t.name));
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("ssid", Integer.valueOf(t.name));
            m.put("cnt", (long) t.total);
            total.add(m);
        }
        boolean tps = "tps".equals(unit);
        List<GwRows.SsidPoint> rows = ssids.isEmpty() ? new ArrayList<GwRows.SsidPoint>()
                : query.selectSsidSeriesFor(p.ssidTable, settings.getCluster(), from, to, stage, acts, ssids, false);
        Map<String, Object> out = head("top", stage + " " + String.join("+", acts), tps ? "条/秒" : "条", null, p, buckets, p.ssidGranularity);
        out.put("series", lines(SeriesBuilder.buildTop(ssids, rows, buckets, p.ssidGranularity / 1000.0, tps)));
        out.put("total", total);
        return out;
    }

    @Override
    public Map<String, Object> ssids(String view) {
        List<String> stages = new ArrayList<String>("channel".equals(view) ? Arrays.asList("outsubmit", "indr")
                : Arrays.asList("insubmit", "outdr"));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("ssids", query.selectSsids("gw_ssid_1h", settings.getCluster(),
                new Date(System.currentTimeMillis() - 7 * GatewayMetricsTables.DAY), stages));
        return out;
    }

    /** the actions of the DR result table, by view */
    static final List<String> CUSTOMER_DR = Arrays.asList("expected", "success", "fail", "expiry_expired", "expiry_delivered",
            "expiry_undeliv", "give_up", "no_request");
    static final List<String> CHANNEL_DR = Arrays.asList("expected", "success", "fail", "none", "late");

    @Override
    public Map<String, Object> drTable(String view, String period) {
        boolean channel = "channel".equals(view);
        GatewayMetricsWindow p = GatewayMetricsWindow.of(period, new Date());
        List<Date> buckets = p.ssidBuckets();
        Date from = buckets.get(0), to = GatewayMetricsTables.end(buckets.get(buckets.size() - 1), p.ssidGranularity);
        List<GwRows.SsidPoint> rows = query.selectSsidTotals(p.ssidTable, settings.getCluster(), from, to,
                channel ? "indr" : "outdr", channel ? CHANNEL_DR : CUSTOMER_DR);
        return drRows(channel, rows, from, to);
    }

    /** a row per ssid: the counts, the never-come (channel: none - late; customer: made at the expiry + given up), the rates */
    public static Map<String, Object> drRows(boolean channel, List<GwRows.SsidPoint> rows, Date from, Date to) {
        Map<Integer, Map<String, Long>> by = new TreeMap<Integer, Map<String, Long>>();
        for (GwRows.SsidPoint r : rows) {
            by.computeIfAbsent(r.ssid, k -> new HashMap<String, Long>()).merge(r.action, r.cnt, Long::sum);
        }
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map.Entry<Integer, Map<String, Long>> e : by.entrySet()) {
            Map<String, Long> c = e.getValue();
            long success = c.getOrDefault("success", 0L), fail = c.getOrDefault("fail", 0L), expected = c.getOrDefault("expected", 0L);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("ssid", e.getKey());
            m.put("expected", expected);
            m.put("success", success);
            m.put("fail", fail);
            if (channel) {
                long none = c.getOrDefault("none", 0L), late = c.getOrDefault("late", 0L);
                m.put("none", Math.max(0L, none - late));
                m.put("late", late);
                m.put("returnRate", expected > 0 ? round1(100.0 * (success + fail) / expected) : null);
            } else {
                long expiry = c.getOrDefault("expiry_expired", 0L) + c.getOrDefault("expiry_delivered", 0L) + c.getOrDefault("expiry_undeliv", 0L);
                m.put("expiry", expiry);
                m.put("giveUp", c.getOrDefault("give_up", 0L));
                m.put("none", expiry + c.getOrDefault("give_up", 0L));
                m.put("noRequest", c.getOrDefault("no_request", 0L));
            }
            m.put("successRate", success + fail > 0 ? round1(100.0 * success / (success + fail)) : null);
            out.add(m);
        }
        out.sort((x, y) -> Long.compare((Long) y.get("none"), (Long) x.get("none")));
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("view", channel ? "channel" : "customer");
        r.put("from", from.getTime());
        r.put("to", to.getTime());
        r.put("rows", out);
        return r;
    }

    static Double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    // ---------------------------------------------------------------- helpers

    static final String[] OVERVIEW_COLUMNS = { "inTps", "outTps", "drTps", "backlog", "lagP95", "rttP95", "e2eP95" };

    /** the column of the overview a metric counts in, null for none */
    static String overviewColumn(int kind, String m) {
        if (kind == GatewayMetricCatalog.COUNTER) {
            if (m.startsWith("business.") && m.endsWith(".received")) {
                return "inTps";
            }
            if (m.endsWith(".smpp_sent") || m.endsWith(".http_sent")) {
                return "outTps";
            }
            return m.endsWith(".sent_to_customer") ? "drTps" : null;
        }
        if (kind == GatewayMetricCatalog.GAUGE) {
            return m.startsWith("redis.stream.") && m.endsWith(".xlen") ? "backlog" : null;
        }
        if (kind == GatewayMetricCatalog.TIMER) {
            if (m.startsWith("stream.lag.")) {
                return "lagP95";
            }
            if (m.startsWith("client.vendor.submit_rtt.")) {
                return m.indexOf('.', "client.vendor.submit_rtt.".length()) < 0 ? "rttP95" : null;   // not by bind
            }
            return m.equals("e2e.submit") ? "e2eP95" : null;
        }
        return null;
    }

    private String cluster() {
        return settings.getCluster();
    }

    /** the module name prefixes as the gateway names its modules (lower case -> as written) */
    static final String[][] MODULE_CASE = {
        { "multismppserver", "MultiSmppServer" }, { "sslsmppserver", "SslSmppServer" },
        { "commonhttpserver", "CommonHttpServer" }, { "peeringtcp2server", "PeeringTcp2Server" },
        { "coreengine", "CoreEngine" }, { "multismppclient", "MultiSmppClient" },
        { "commonhttpclient", "CommonHttpClient" }, { "msgqueuemonitor", "MsgQueueMonitor" },
    };

    /**
     * coreengine1#1 -> CoreEngine1（gw-test-1） (the host whose agent reads its metrics file; 节点1 when none does),
     * coreengine1 (the format before #node) -> CoreEngine1（旧）, host#gw-test-1 -> gw-test-1
     */
    Function<String, String> moduleNamer() {
        Map<String, String> hostOf = new HashMap<String, String>();
        for (GwRows.AgentRow a : query.selectAgents(settings.getCluster())) {
            for (String m : modulesOfHeartbeat(a.heartbeat)) {
                hostOf.put(m, a.host);
            }
        }
        return key -> moduleLabel(key, hostOf);
    }

    public static String moduleLabel(String key, Map<String, String> hostOf) {
        String host = GatewayMetricPanels.HOST_MODULE + "#";
        if (key.startsWith(host)) {
            return key.substring(host.length());
        }
        int hash = key.indexOf('#');
        String base = hash < 0 ? key : key.substring(0, hash);
        String shown = base;
        for (String[] c : MODULE_CASE) {
            if (base.startsWith(c[0])) {
                shown = c[1] + base.substring(c[0].length());
                break;
            }
        }
        if (hash < 0) {
            return shown + "（旧）";
        }
        String h = hostOf.get(base);
        return shown + "（" + (h != null ? h : "节点" + key.substring(hash + 1)) + "）";
    }

    /**
     * host -> the latest minute of its host window: cpuPct, memPct, the fullest disk (diskPct, disk) and load, rounded;
     * the hosts without one in the last 3 minutes are left out
     */
    private Map<String, Map<String, Object>> hostStats(String cluster, long now) {
        Map<String, Map<String, Object>> out = new HashMap<String, Map<String, Object>>();
        Map<String, Date> latest = new HashMap<String, Date>();
        Date from = new Date(now - 3 * GatewayMetricsTables.MINUTE);
        List<String> likes = new ArrayList<String>(Arrays.asList(like("host.")));
        List<String> hosts = new ArrayList<String>(Collections.singletonList(like(GatewayMetricPanels.HOST_MODULE + "#")));
        List<GwRows.Point> rows = query.selectPoints("gw_metric_1m", cluster, from, new Date(now + GatewayMetricsTables.MINUTE),
                new ArrayList<String>(), likes, hosts, null, false);
        for (GwRows.Point r : rows) {
            String h = r.module.substring(GatewayMetricPanels.HOST_MODULE.length() + 1);
            Date d = latest.get(h);
            if (d == null || r.bucket.after(d)) {
                latest.put(h, r.bucket);
            }
        }
        for (GwRows.Point r : rows) {
            String h = r.module.substring(GatewayMetricPanels.HOST_MODULE.length() + 1);
            if (!r.bucket.equals(latest.get(h)) || r.n <= 0) {
                continue;
            }
            Map<String, Object> m = out.computeIfAbsent(h, x -> new LinkedHashMap<String, Object>());
            double v = Math.round(r.s / r.n * 10.0) / 10.0;   // the minute's average
            if ("host.cpu.used_pct".equals(r.metric)) {
                m.put("cpuPct", v);
            } else if ("host.mem.used_pct".equals(r.metric)) {
                m.put("memPct", v);
            } else if ("host.load.1m".equals(r.metric)) {
                m.put("load", v);
            } else if (r.metric.startsWith("host.disk.") && r.metric.endsWith(".used_pct")) {
                Object was = m.get("diskPct");
                if (was == null || (Double) was < v) {
                    m.put("diskPct", v);
                    m.put("disk", r.metric.substring("host.disk.".length(), r.metric.length() - ".used_pct".length()));
                }
            }
        }
        return out;
    }

    /** the buckets the selected modules reported anything in */
    private boolean[] reported(GatewayMetricsWindow p, List<Date> buckets, String moduleType, String module) {
        Map<Long, Integer> index = new HashMap<Long, Integer>();
        for (int i = 0; i < buckets.size(); i++) {
            index.put(buckets.get(i).getTime(), i);
        }
        boolean[] out = new boolean[buckets.size()];
        Date to = GatewayMetricsTables.end(buckets.get(buckets.size() - 1), p.metricGranularity);
        for (Date d : query.selectBuckets(p.metricTable, settings.getCluster(), buckets.get(0), to, modulePrefixes(moduleType),
                blankToNull(module), p.metricByDay)) {
            Integer i = d == null ? null : index.get(d.getTime());
            if (i != null) {
                out[i] = true;
            }
        }
        return out;
    }

    private List<GwRows.Point> points(GatewayMetricPanels.Panel panel, GatewayMetricsWindow p, List<Date> buckets,
            String moduleType, String module, String rssid) {
        Set<String> names = new LinkedHashSet<String>();
        Set<String> likes = new LinkedHashSet<String>();
        for (GatewayMetricPanels.Curve c : panel.curves) {
            if (c.mode == GatewayMetricPanels.Mode.RATIO) {
                continue;
            }
            if (c.names != null) {
                names.addAll(c.names);
            } else if (panel.byRssid && rssid != null && !rssid.trim().isEmpty()) {
                names.add(c.prefix + rssid.trim() + c.suffix);
            } else {
                likes.add(like(c.prefix));
            }
        }
        // the thresholds come from the hosts' windows whatever modules are selected
        Set<String> thresholds = new LinkedHashSet<String>();
        for (GatewayMetricPanels.Curve c : panel.curves) {
            if (c.mode == GatewayMetricPanels.Mode.THRESHOLD) {
                names.removeAll(c.names);
                thresholds.addAll(c.names);
            }
        }
        Date from = buckets.get(0);
        Date to = GatewayMetricsTables.end(buckets.get(buckets.size() - 1), p.metricGranularity);
        List<String> hostModules = new ArrayList<String>(Collections.singletonList(like(GatewayMetricPanels.HOST_MODULE + "#")));
        List<GwRows.Point> extra = thresholds.isEmpty() ? Collections.<GwRows.Point>emptyList()
                : query.selectPoints(p.metricTable, cluster(), from, to, thresholds, new ArrayList<String>(), hostModules, null, p.metricByDay);
        if (!extra.isEmpty()) {
            List<GwRows.Point> all = new ArrayList<GwRows.Point>(extra);
            all.addAll(modulePoints(panel, p, from, to, names, likes, moduleType, module, hostModules));
            return all;
        }
        return modulePoints(panel, p, from, to, names, likes, moduleType, module, hostModules);
    }

    private List<GwRows.Point> modulePoints(GatewayMetricPanels.Panel panel, GatewayMetricsWindow p, Date from, Date to,
            Set<String> names, Set<String> likes, String moduleType, String module, List<String> hostModules) {
        if (names.isEmpty() && likes.isEmpty()) {
            return new ArrayList<GwRows.Point>();
        }
        if (panel.hosts) {
            return query.selectPoints(p.metricTable, cluster(), from, to, names, likes, hostModules, null, p.metricByDay);
        }
        return query.selectPoints(p.metricTable, settings.getCluster(), from, to, names, likes, modulePrefixes(moduleType),
                blankToNull(module), p.metricByDay);
    }

    private List<Map<String, Object>> alertMarks(GatewayMetricsWindow p, List<Date> buckets, String moduleType, String module) {
        List<Map<String, Object>> marks = new ArrayList<Map<String, Object>>();
        long from = buckets.get(0).getTime();
        List<String> labels = GatewayMetricsPeriod.labels(buckets, p.metricGranularity);
        for (GwRows.AlertRow a : query.selectAlerts(settings.getCluster(), from, System.currentTimeMillis() + 1,
                modulePrefixes(moduleType), blankToNull(module), 200)) {
            int i = Collections.binarySearch(buckets, GatewayMetricsTables.floor(new Date(a.ts), p.metricGranularity));
            if (i < 0) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("time", labels.get(i));
            m.put("alert", a.alert);
            m.put("module", a.module);
            m.put("metric", a.metric);
            m.put("value", a.value);
            marks.add(m);
        }
        return marks;
    }

    private static Map<String, Object> head(String id, String title, String unit, String unit2, GatewayMetricsWindow p,
            List<Date> buckets, long granularity) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("panel", id);
        out.put("title", title);
        out.put("unit", unit);
        out.put("unit2", unit2);
        out.put("period", p.code);
        out.put("granularity", granularity / 1000);
        out.put("timeList", GatewayMetricsPeriod.labels(buckets, granularity));
        return out;
    }

    private static List<Map<String, Object>> lines(List<SeriesBuilder.Line> lines) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (SeriesBuilder.Line l : lines) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("name", l.name);
            m.put("key", l.key);
            m.put("yAxis", l.yAxis);
            m.put("role", l.role);
            m.put("legacy", l.legacy);
            m.put("data", Arrays.asList(l.data));
            out.add(m);
        }
        return out;
    }

    private static GatewayMetricPanels.Panel panel(String id) {
        GatewayMetricPanels.Panel p = GatewayMetricPanels.SYSTEM.get(id);
        if (p == null) {
            throw new IllegalArgumentException("no such panel: " + id);
        }
        return p;
    }

    /** a LIKE pattern for the names starting with prefix (_ and % escaped) */
    static String like(String prefix) {
        return prefix.replace("\\", "\\\\").replace("_", "\\_").replace("%", "\\%") + "%";
    }

    static List<String> modulePrefixes(String moduleType) {
        List<String> prefixes = moduleType == null ? null : TYPES.get(moduleType.trim());
        if (prefixes == null) {
            return null;
        }
        List<String> out = new ArrayList<String>();
        for (String p : prefixes) {
            out.add(like(p));
        }
        return out;
    }

    static String typeOf(String module) {
        for (Map.Entry<String, List<String>> e : TYPES.entrySet()) {
            for (String p : e.getValue()) {
                if (module.startsWith(p)) {
                    return e.getKey();
                }
            }
        }
        return "other";
    }

    /** the modules an agent reads: CoreEngine1_metrics.log -> coreengine1 */
    static List<String> modulesOfHeartbeat(String heartbeat) {
        List<String> out = new ArrayList<String>();
        if (heartbeat == null || heartbeat.isEmpty()) {
            return out;
        }
        try {
            JSONArray files = JSON.parseObject(heartbeat).getJSONArray("files");
            if (files != null) {
                for (int i = 0; i < files.size(); i++) {
                    JSONObject f = files.getJSONObject(i);
                    String name = f == null ? null : f.getString("name");
                    if (name != null && name.endsWith("_metrics.log")) {
                        out.add(name.substring(0, name.length() - "_metrics.log".length()).toLowerCase());
                    }
                }
            }
        } catch (Exception e) {
            // a heartbeat that is not JSON: no modules known for that host
        }
        return out;
    }

    private static String blankToNull(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }
}
