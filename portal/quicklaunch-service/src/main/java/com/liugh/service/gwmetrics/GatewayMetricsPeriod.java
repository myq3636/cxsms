package com.liugh.service.gwmetrics;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

/**
 * The period drop-down of the charts (Decisions 6): the range, the table and the granularity of the system metrics and
 * of the counts by ssid. "y" reads gw_metric_1h by day (DATE(bucket_time)).
 */
public enum GatewayMetricsPeriod {
    H3("3h", 3 * GatewayMetricsTables.HOUR, "gw_metric_1m", GatewayMetricsTables.MINUTE, false, "gw_ssid_5m", GatewayMetricsTables.FIVE),
    H6("6h", 6 * GatewayMetricsTables.HOUR, "gw_metric_1m", GatewayMetricsTables.MINUTE, false, "gw_ssid_5m", GatewayMetricsTables.FIVE),
    H24("24h", GatewayMetricsTables.DAY, "gw_metric_5m", GatewayMetricsTables.FIVE, false, "gw_ssid_5m", GatewayMetricsTables.FIVE),
    WEEK("w", 7 * GatewayMetricsTables.DAY, "gw_metric_1h", GatewayMetricsTables.HOUR, false, "gw_ssid_1h", GatewayMetricsTables.HOUR),
    MONTH("m", 31 * GatewayMetricsTables.DAY, "gw_metric_1h", GatewayMetricsTables.HOUR, false, "gw_ssid_1d", GatewayMetricsTables.DAY),
    YEAR("y", 365 * GatewayMetricsTables.DAY, "gw_metric_1h", GatewayMetricsTables.DAY, true, "gw_ssid_1d", GatewayMetricsTables.DAY);

    public final String code;
    public final long range;
    public final String metricTable;
    public final long metricGranularity;
    /** the metric table read by day */
    public final boolean metricByDay;
    public final String ssidTable;
    public final long ssidGranularity;

    GatewayMetricsPeriod(String code, long range, String metricTable, long metricGranularity, boolean metricByDay,
            String ssidTable, long ssidGranularity) {
        this.code = code;
        this.range = range;
        this.metricTable = metricTable;
        this.metricGranularity = metricGranularity;
        this.metricByDay = metricByDay;
        this.ssidTable = ssidTable;
        this.ssidGranularity = ssidGranularity;
    }

    public static GatewayMetricsPeriod of(String code) {
        for (GatewayMetricsPeriod p : values()) {
            if (p.code.equalsIgnoreCase(code == null ? "" : code.trim())) {
                return p;
            }
        }
        return H3;
    }

    /** the bucket starts from (now - range) to now, oldest first */
    public static List<Date> buckets(Date now, long range, long granularity) {
        List<Date> out = new ArrayList<Date>();
        Date last = GatewayMetricsTables.floor(now, granularity);
        Date t = GatewayMetricsTables.floor(new Date(now.getTime() - range), granularity);
        while (!t.after(last)) {
            out.add(t);
            t = GatewayMetricsTables.end(t, granularity);
        }
        return out;
    }

    /** the time axis as the other monitor charts show it: yy-MM-dd HH:mm, yy-MM-dd HH, yy-MM-dd */
    public static List<String> labels(List<Date> buckets, long granularity) {
        SimpleDateFormat f = new SimpleDateFormat(granularity >= GatewayMetricsTables.DAY ? "yy-MM-dd"
                : granularity >= GatewayMetricsTables.HOUR ? "yy-MM-dd HH" : "yy-MM-dd HH:mm");
        List<String> out = new ArrayList<String>();
        for (Date d : buckets) {
            out.add(f.format(d));
        }
        return out;
    }

    /** the bucket a label of yyyyMMddHHmm (the click of a chart) falls in */
    public static Date parseTime(String yyyyMMddHHmm) {
        try {
            SimpleDateFormat f = new SimpleDateFormat(yyyyMMddHHmm.length() == 8 ? "yyyyMMdd"
                    : yyyyMMddHHmm.length() == 10 ? "yyyyMMddHH" : "yyyyMMddHHmm");
            f.setLenient(false);
            return f.parse(yyyyMMddHHmm);
        } catch (Exception e) {
            Calendar c = Calendar.getInstance();
            return c.getTime();
        }
    }
}
