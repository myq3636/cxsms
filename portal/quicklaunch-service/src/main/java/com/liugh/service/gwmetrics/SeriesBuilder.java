package com.liugh.service.gwmetrics;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

import com.liugh.entity.gwmetrics.GwRows;

/**
 * The stored rows of a panel into its chart lines (Decisions 8), without the database:
 * <ul>
 * <li>counter: TPS = the messages of all modules and metrics of the curve / the bucket's seconds</li>
 * <li>gauge: each module's average (or its max, stat "max") summed over the modules and metrics</li>
 * <li>timer: avg = sum(avg x count) / count, p50 likewise; p95, p99, max: the highest of the modules (an upper bound)</li>
 * <li>ratio: of / over x 100, null without a denominator</li>
 * </ul>
 * A bucket without data is null (the line breaks). A counter is 0 instead in the buckets the modules reported in: the
 * gateway leaves out the counters that are 0 (Metrics.PrintZero=false). Curves named "_..." only feed ratios.
 */
public final class SeriesBuilder {
    /** one line */
    public static final class Line {
        public final String name;
        public final String key;
        public final int yAxis;
        public final Double[] data;
        /** "threshold" for a THRESHOLD curve (drawn dashed), "" otherwise */
        public final String role;
        /** a module of the old format (no #node, before 2026-11-27): hidden at first on the page */
        public final boolean legacy;

        Line(String name, String key, int yAxis, Double[] data) {
            this(name, key, yAxis, data, "", false);
        }

        Line(String name, String key, int yAxis, Double[] data, String role, boolean legacy) {
            this.name = name;
            this.key = key;
            this.yAxis = yAxis;
            this.data = data;
            this.role = role;
            this.legacy = legacy;
        }

        double weight() {
            double w = 0;
            for (Double d : data) {
                if (d != null) {
                    w += Math.abs(d);
                }
            }
            return w;
        }
    }

    private static final class Acc {
        double s;
        long n;
        double mx;
        double p50;
        double p95 = Double.NaN;
        double p99 = Double.NaN;
        boolean any;
        /** gauges: the per module values summed */
        double gaugeSum;
        /** timers: the samples, for the top N */
        long samples;
    }

    private SeriesBuilder() {
    }

    /**
     * @param buckets the bucket starts of the axis, oldest first
     * @param seconds the seconds of a bucket (a counter's messages / seconds = TPS)
     * @param stat the timer statistic asked for (avg, p50, p95, p99, max)
     */
    public static List<Line> build(GatewayMetricPanels.Panel panel, List<GwRows.Point> rows, List<Date> buckets,
            double seconds, String stat) {
        return build(panel, rows, buckets, seconds, stat, null);
    }

    /**
     * @param reported the buckets the modules reported anything in (null: not known, no counter is made 0)
     */
    public static List<Line> build(GatewayMetricPanels.Panel panel, List<GwRows.Point> rows, List<Date> buckets,
            double seconds, String stat, boolean[] reported) {
        return build(panel, rows, buckets, seconds, stat, reported, null);
    }

    /**
     * @param moduleName the module as shown (coreengine1#1 -> CoreEngine1（gw-test-1）), null: as stored
     */
    public static List<Line> build(GatewayMetricPanels.Panel panel, List<GwRows.Point> rows, List<Date> buckets,
            double seconds, String stat, boolean[] reported, Function<String, String> moduleName) {
        Map<Long, Integer> index = new HashMap<Long, Integer>();
        for (int i = 0; i < buckets.size(); i++) {
            index.put(buckets.get(i).getTime(), i);
        }
        List<Line> all = new ArrayList<Line>();
        Map<String, Line> byLabel = new HashMap<String, Line>();
        for (GatewayMetricPanels.Curve c : panel.curves) {
            if (c.mode == GatewayMetricPanels.Mode.RATIO) {
                continue;
            }
            if (c.mode == GatewayMetricPanels.Mode.THRESHOLD) {
                Line t = threshold(c, rows, index, buckets.size());
                if (t != null) {
                    all.add(t);
                }
                continue;
            }
            String st = c.stat != null ? c.stat : (stat == null || stat.isEmpty() ? (c.kind == GatewayMetricCatalog.GAUGE ? "avg" : "p95") : stat);
            Map<String, Acc[]> lines = new TreeMap<String, Acc[]>();
            Map<String, Long> samples = new HashMap<String, Long>();
            for (GwRows.Point p : rows) {
                if (p.kind != c.kind) {
                    continue;
                }
                String key = c.keyOf(p.metric);
                if (key == null) {
                    continue;
                }
                if (c.mode == GatewayMetricPanels.Mode.MODULES) {
                    key = p.module;
                } else if (c.mode == GatewayMetricPanels.Mode.MODULE_EACH) {
                    key = p.module + "|" + key;
                }
                Integer i = index.get(p.bucket.getTime());
                if (i == null) {
                    continue;
                }
                Acc[] accs = lines.get(key);
                if (accs == null) {
                    accs = new Acc[buckets.size()];
                    lines.put(key, accs);
                }
                Acc a = accs[i];
                if (a == null) {
                    a = new Acc();
                    accs[i] = a;
                }
                add(a, p, c.kind, st);
                samples.put(key, (samples.containsKey(key) ? samples.get(key) : 0L) + Math.max(1, p.n));
            }
            List<Line> made = new ArrayList<Line>();
            for (Map.Entry<String, Acc[]> e : lines.entrySet()) {
                Double[] data = new Double[buckets.size()];
                for (int i = 0; i < data.length; i++) {
                    data[i] = value(e.getValue()[i], c.kind, st, seconds);
                }
                zeroCounters(data, c.kind, reported);
                String name = c.mode == GatewayMetricPanels.Mode.SUM ? c.label
                        : c.mode == GatewayMetricPanels.Mode.MODULE_EACH ? moduleEachName(e.getKey())
                        : c.mode == GatewayMetricPanels.Mode.MODULES && moduleName != null ? c.label.replace("{key}", moduleName.apply(e.getKey()))
                        : c.label.replace("{key}", keyName(e.getKey()));
                boolean legacy = c.mode == GatewayMetricPanels.Mode.MODULES && e.getKey().indexOf('#') < 0;
                made.add(new Line(name, e.getKey(), c.yAxis, data, "", legacy));
            }
            if (c.mode == GatewayMetricPanels.Mode.SUM && made.isEmpty()) {
                Double[] data = new Double[buckets.size()];
                zeroCounters(data, c.kind, reported);
                made.add(new Line(c.label, "", c.yAxis, data));
            }
            if (c.mode == GatewayMetricPanels.Mode.EACH && panel.topN > 0 && made.size() > panel.topN) {
                final Map<String, Long> w = samples;
                made.sort((x, y) -> Long.compare(w.get(y.key), w.get(x.key)));
                made = new ArrayList<Line>(made.subList(0, panel.topN));
            }
            for (Line l : made) {
                byLabel.put(l.name, l);
                all.add(l);
            }
        }
        for (GatewayMetricPanels.Curve c : panel.curves) {
            if (c.mode != GatewayMetricPanels.Mode.RATIO) {
                continue;
            }
            Line of = byLabel.get(c.of), over = byLabel.get(c.over);
            Double[] data = new Double[buckets.size()];
            for (int i = 0; i < data.length; i++) {
                Double a = of == null ? null : of.data[i], b = over == null ? null : over.data[i];
                data[i] = a == null || b == null || b <= 0 ? null : round(a / b * 100.0);
            }
            all.add(new Line(c.label, "", c.yAxis, data));
        }
        List<Line> shown = new ArrayList<Line>();
        for (Line l : all) {
            if (!l.name.startsWith("_")) {
                shown.add(l);
            }
        }
        return shown;
    }

    /** the highest of the hosts' reported thresholds in each bucket (their average there); null without one */
    private static Line threshold(GatewayMetricPanels.Curve c, List<GwRows.Point> rows, Map<Long, Integer> index, int size) {
        Double[] data = new Double[size];
        boolean any = false;
        for (GwRows.Point p : rows) {
            Integer i = index.get(p.bucket.getTime());
            if (i == null || p.kind != GatewayMetricCatalog.GAUGE || !c.names.contains(p.metric) || p.n <= 0) {
                continue;
            }
            double v = round(p.s / p.n);
            if (v > 0 && (data[i] == null || data[i] < v)) {
                data[i] = v;
                any = true;
            }
        }
        return any ? new Line(c.label, "threshold", c.yAxis, data, "threshold", false) : null;
    }

    /** a counter's missing buckets in which the modules reported: 0 */
    private static void zeroCounters(Double[] data, int kind, boolean[] reported) {
        if (kind != GatewayMetricCatalog.COUNTER || reported == null) {
            return;
        }
        for (int i = 0; i < data.length && i < reported.length; i++) {
            if (data[i] == null && reported[i]) {
                data[i] = 0.0;
            }
        }
    }

    private static void add(Acc a, GwRows.Point p, int kind, String stat) {
        a.any = true;
        if (kind == GatewayMetricCatalog.GAUGE) {
            a.gaugeSum += "max".equals(stat) ? p.mx : (p.n > 0 ? p.s / p.n : 0);
            return;
        }
        a.s += p.s;
        a.n += p.n;
        a.mx = Math.max(a.mx, p.mx);
        if (p.p50 != null) {
            a.p50 += p.p50;
        }
        if (p.p95 != null) {
            a.p95 = Double.isNaN(a.p95) ? p.p95 : Math.max(a.p95, p.p95);
        }
        if (p.p99 != null) {
            a.p99 = Double.isNaN(a.p99) ? p.p99 : Math.max(a.p99, p.p99);
        }
    }

    private static Double value(Acc a, int kind, String stat, double seconds) {
        if (a == null || !a.any) {
            return null;
        }
        if (kind == GatewayMetricCatalog.COUNTER) {
            return roundRate(a.s / seconds);
        }
        if (kind == GatewayMetricCatalog.GAUGE) {
            return round(a.gaugeSum);
        }
        switch (stat) {
            case "avg": return a.n > 0 ? round(a.s / a.n) : null;
            case "p50": return a.n > 0 ? round(a.p50 / a.n) : null;
            case "p99": return Double.isNaN(a.p99) ? null : round(a.p99);
            case "max": return round(a.mx);
            default: return Double.isNaN(a.p95) ? null : round(a.p95);
        }
    }

    /** host#gw-test-1|disk.mnt -> gw-test-1 磁盘 mnt */
    static String moduleEachName(String key) {
        int bar = key.indexOf('|');
        String module = key.substring(0, bar);
        String host = GatewayMetricPanels.HOST_MODULE + "#";
        return (module.startsWith(host) ? module.substring(host.length()) : module) + " " + keyName(key.substring(bar + 1));
    }

    static String keyName(String key) {
        String n = GatewayMetricPanels.KEY_NAMES.get(key);
        if (n != null) {
            return n;
        }
        // defer.wait.{consumer}.{reason}
        int dot = key.indexOf('.');
        if (dot > 0) {
            String c = GatewayMetricPanels.KEY_NAMES.get(key.substring(0, dot));
            if (c != null) {
                return c + " " + key.substring(dot + 1);
            }
        }
        return key;
    }

    static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /** a rate to 4 decimals: the page may show it per minute (x 60), 0.0167 TPS is 1 a minute, not 1.2 */
    static double roundRate(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    /** the ssid panels: messages (or messages / seconds) of the actions of each curve, summed */
    public static List<Line> buildSsid(GatewayMetricPanels.SsidPanel panel, List<GwRows.SsidPoint> rows, List<Date> buckets,
            double seconds, boolean tps) {
        Map<Long, Integer> index = new HashMap<Long, Integer>();
        for (int i = 0; i < buckets.size(); i++) {
            index.put(buckets.get(i).getTime(), i);
        }
        Map<String, Line> byLabel = new LinkedHashMap<String, Line>();
        for (GatewayMetricPanels.SsidCurve c : panel.curves) {
            if (c.isRatio()) {
                continue;
            }
            long[] cnt = new long[buckets.size()];
            boolean[] any = new boolean[buckets.size()];
            for (GwRows.SsidPoint p : rows) {
                Integer i = index.get(p.bucket.getTime());
                if (i == null || !c.stage.equals(p.stage) || !c.actions.contains(p.action)) {
                    continue;
                }
                cnt[i] += p.cnt;
                any[i] = true;
            }
            Double[] data = new Double[buckets.size()];
            for (int i = 0; i < data.length; i++) {
                data[i] = any[i] ? (tps ? roundRate(cnt[i] / seconds) : (double) cnt[i]) : null;
            }
            byLabel.put(c.label, new Line(c.label, "", c.yAxis, data));
        }
        List<Line> out = new ArrayList<Line>();
        for (GatewayMetricPanels.SsidCurve c : panel.curves) {
            if (!c.isRatio()) {
                continue;
            }
            Line of = byLabel.get(c.of), over = byLabel.get(c.over);
            Double[] data = new Double[buckets.size()];
            for (int i = 0; i < data.length; i++) {
                Double a = of == null ? null : of.data[i], b = over == null ? null : over.data[i];
                data[i] = a == null || b == null || b <= 0 ? null : round(a / b * 100.0);
            }
            byLabel.put(c.label, new Line(c.label, "", c.yAxis, data));
        }
        for (Line l : byLabel.values()) {
            if (!l.name.startsWith("_")) {
                out.add(l);
            }
        }
        return out;
    }

    /** the top N: one line per ssid */
    public static List<Line> buildTop(List<Integer> ssids, List<GwRows.SsidPoint> rows, List<Date> buckets, double seconds,
            boolean tps) {
        Map<Long, Integer> index = new HashMap<Long, Integer>();
        for (int i = 0; i < buckets.size(); i++) {
            index.put(buckets.get(i).getTime(), i);
        }
        List<Line> out = new ArrayList<Line>();
        for (Integer ssid : ssids) {
            Double[] data = new Double[buckets.size()];
            for (GwRows.SsidPoint p : rows) {
                Integer i = index.get(p.bucket.getTime());
                if (i == null || p.ssid != ssid) {
                    continue;
                }
                double v = (data[i] == null ? 0 : (tps ? data[i] * seconds : data[i])) + p.cnt;
                data[i] = tps ? roundRate(v / seconds) : v;
            }
            out.add(new Line(String.valueOf(ssid), String.valueOf(ssid), 0, data));
        }
        return out;
    }
}
