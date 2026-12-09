package com.liugh.service.gwmetrics;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The time window of a chart, from the period parameter of the APIs (docs/网关监控页面优化.md 第 9 节):
 * <ul>
 * <li>a preset of GatewayMetricsPeriod (3h, 6h, 24h, w, m, y): the last range up to now</li>
 * <li>yyyyMMddHHmm-yyyyMMddHHmm: from - to; the granularity by the length, coarser when the finer table no longer
 * keeps the start (gw.metrics.retention.* at their defaults)</li>
 * <li>either with ~{n}d (~1d, ~7d): the same window n days earlier, for the comparison with yesterday or last week</li>
 * </ul>
 * Kept in the period string so that the APIs' parameters stay as they are.
 */
public final class GatewayMetricsWindow {
    private static final Pattern CUSTOM = Pattern.compile("^(\\d{12})-(\\d{12})$");
    private static final Pattern SHIFT = Pattern.compile("^(.*)~(\\d{1,3})d$");
    /** the longest custom window */
    static final long MAX_RANGE = 400 * GatewayMetricsTables.DAY;

    public final String code;
    /** the start of the window and its end (now for a preset), the shift already taken off */
    public final Date from;
    public final Date to;
    public final String metricTable;
    public final long metricGranularity;
    public final boolean metricByDay;
    public final String ssidTable;
    public final long ssidGranularity;
    /** a custom window (no automatic refresh on the page) */
    public final boolean custom;

    private GatewayMetricsWindow(String code, Date from, Date to, String metricTable, long metricGranularity,
            boolean metricByDay, String ssidTable, long ssidGranularity, boolean custom) {
        this.code = code;
        this.from = from;
        this.to = to;
        this.metricTable = metricTable;
        this.metricGranularity = metricGranularity;
        this.metricByDay = metricByDay;
        this.ssidTable = ssidTable;
        this.ssidGranularity = ssidGranularity;
        this.custom = custom;
    }

    public static GatewayMetricsWindow of(String period, Date now) {
        String code = period == null ? "" : period.trim();
        long shift = 0;
        String base = code;
        Matcher sm = SHIFT.matcher(code);
        if (sm.matches()) {
            base = sm.group(1);
            shift = Long.parseLong(sm.group(2)) * GatewayMetricsTables.DAY;
        }
        Matcher cm = CUSTOM.matcher(base);
        if (cm.matches()) {
            Date from = parse(cm.group(1)), to = parse(cm.group(2));
            if (from != null && to != null && to.after(from)) {
                if (to.getTime() - from.getTime() > MAX_RANGE) {
                    from = new Date(to.getTime() - MAX_RANGE);
                }
                return custom(code, new Date(from.getTime() - shift), new Date(to.getTime() - shift), now);
            }
        }
        GatewayMetricsPeriod p = GatewayMetricsPeriod.of(base);
        Date to = new Date(now.getTime() - shift);
        return new GatewayMetricsWindow(code.isEmpty() ? p.code : code, new Date(to.getTime() - p.range), to, p.metricTable,
                p.metricGranularity, p.metricByDay, p.ssidTable, p.ssidGranularity, false);
    }

    /** the finest table that keeps the start and gives a reasonable number of points */
    private static GatewayMetricsWindow custom(String code, Date from, Date to, Date now) {
        long span = to.getTime() - from.getTime();
        long age = now.getTime() - from.getTime();
        long day = GatewayMetricsTables.DAY;
        String mt;
        long mg;
        boolean byDay = false;
        if (span <= 6 * GatewayMetricsTables.HOUR && age <= 3 * day) {
            mt = "gw_metric_1m";
            mg = GatewayMetricsTables.MINUTE;
        } else if (span <= 2 * day && age <= 35 * day) {
            mt = "gw_metric_5m";
            mg = GatewayMetricsTables.FIVE;
        } else if (span <= 62 * day) {
            mt = "gw_metric_1h";
            mg = GatewayMetricsTables.HOUR;
        } else {
            mt = "gw_metric_1h";
            mg = day;
            byDay = true;
        }
        String st;
        long sg;
        if (span <= 2 * day && age <= 15 * day) {
            st = "gw_ssid_5m";
            sg = GatewayMetricsTables.FIVE;
        } else if (span <= 62 * day && age <= 90 * day) {
            st = "gw_ssid_1h";
            sg = GatewayMetricsTables.HOUR;
        } else {
            st = "gw_ssid_1d";
            sg = day;
        }
        return new GatewayMetricsWindow(code, from, to, mt, mg, byDay, st, sg, true);
    }

    /** the bucket starts of the window at a granularity, oldest first; a preset as GatewayMetricsPeriod.buckets */
    public List<Date> buckets(long granularity) {
        if (!custom) {
            return GatewayMetricsPeriod.buckets(to, to.getTime() - from.getTime(), granularity);
        }
        List<Date> out = new ArrayList<Date>();
        Date last = GatewayMetricsTables.floor(new Date(to.getTime() - 1), granularity);
        Date t = GatewayMetricsTables.floor(from, granularity);
        while (!t.after(last)) {
            out.add(t);
            t = GatewayMetricsTables.end(t, granularity);
        }
        return out;
    }

    public List<Date> metricBuckets() {
        return buckets(metricGranularity);
    }

    public List<Date> ssidBuckets() {
        return buckets(ssidGranularity);
    }

    private static Date parse(String yyyyMMddHHmm) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmm");
            f.setLenient(false);
            return f.parse(yyyyMMddHHmm);
        } catch (Exception e) {
            return null;
        }
    }
}
