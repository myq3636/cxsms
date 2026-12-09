package com.liugh.service.gwmetrics;

import java.util.Calendar;
import java.util.Date;

/**
 * The gw_metric_* tables, their bucket sizes and the rollup chain (Decisions 5): gw_metric_1m -> 5m -> 1h,
 * gw_ssid_5m -> 1h -> 1d. Only these names go into the SQL (${table}). Buckets are local time; a day starts at local
 * midnight.
 */
public final class GatewayMetricsTables {
    public static final long MINUTE = 60_000L;
    public static final long FIVE = 5 * MINUTE;
    public static final long HOUR = 60 * MINUTE;
    public static final long DAY = 24 * HOUR;

    /** one step of the rollup: the dirty rows of src name buckets of src; dst's bucket of size is rewritten */
    public enum Step {
        METRIC_5M("gw_metric_1m", "gw_metric_5m", FIVE, true, "gw_metric_5m"),
        METRIC_1H("gw_metric_5m", "gw_metric_1h", HOUR, true, null),
        SSID_1H("gw_ssid_5m", "gw_ssid_1h", HOUR, false, "gw_ssid_1h"),
        SSID_1D("gw_ssid_1h", "gw_ssid_1d", DAY, false, null);

        public final String src;
        public final String dst;
        public final long size;
        public final boolean metrics;
        /** the dirty table name marked for the next step, null at the end of the chain */
        public final String next;

        Step(String src, String dst, long size, boolean metrics, String next) {
            this.src = src;
            this.dst = dst;
            this.size = size;
            this.metrics = metrics;
            this.next = next;
        }
    }

    public static final String[] METRIC_TABLES = { "gw_metric_1m", "gw_metric_5m", "gw_metric_1h" };
    public static final String[] SSID_TABLES = { "gw_ssid_5m", "gw_ssid_1h", "gw_ssid_1d" };

    private GatewayMetricsTables() {
    }

    /** the start of the bucket of size holding t (a day: local midnight) */
    public static Date floor(Date t, long size) {
        if (size == DAY) {
            Calendar c = Calendar.getInstance();
            c.setTime(t);
            c.set(Calendar.HOUR_OF_DAY, 0);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            return c.getTime();
        }
        long ms = t.getTime();
        long offset = java.util.TimeZone.getDefault().getOffset(ms);
        // hours and smaller: aligned to local time too (an offset of a whole hour changes nothing; half-hour zones do)
        return new Date(((ms + offset) / size) * size - offset);
    }

    /** the end of the bucket starting at from */
    public static Date end(Date from, long size) {
        if (size == DAY) {
            Calendar c = Calendar.getInstance();
            c.setTime(from);
            c.add(Calendar.DAY_OF_MONTH, 1);
            return c.getTime();
        }
        return new Date(from.getTime() + size);
    }

    public static boolean known(String table) {
        for (String t : METRIC_TABLES) {
            if (t.equals(table)) {
                return true;
            }
        }
        for (String t : SSID_TABLES) {
            if (t.equals(table)) {
                return true;
            }
        }
        return false;
    }
}
