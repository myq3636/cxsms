package com.liugh.entity.gwmetrics;

import java.util.Date;

/**
 * The rows the gateway metrics ingest writes (db/2026-11-25-gateway-metrics.sql). Plain holders for GwMetricMapper.xml;
 * MyBatis reads their fields.
 */
public final class GwRows {
    private GwRows() {
    }

    /** gw_metric_window: one window taken */
    public static final class WindowKey {
        public final String module;
        public final String node;
        public final long ts;

        public WindowKey(String module, String node, long ts) {
            this.module = module;
            this.node = node;
            this.ts = ts;
        }

        public String key() {
            return module + "|" + node + "|" + ts;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof WindowKey && ((WindowKey) o).key().equals(key());
        }

        @Override
        public int hashCode() {
            return key().hashCode();
        }
    }

    /** gw_metric_1m: one metric of one module in one minute, added to what is there */
    public static final class Metric {
        public final Date bucketTime;
        public final String module;
        public final String metric;
        public final int kind;
        public double vSum;
        public long vN;
        public double vMax;
        public Double p50Sum;
        public Double p95;
        public Double p99;

        public Metric(Date bucketTime, String module, String metric, int kind) {
            this.bucketTime = bucketTime;
            this.module = module;
            this.metric = metric;
            this.kind = kind;
        }

        /** the primary key order (cluster, metric, module, bucket_time): rows written in it take their locks in one order */
        public String sortKey() {
            return metric + "\u0001" + module + "\u0001" + String.format("%015d", bucketTime.getTime());
        }
    }

    /** gw_ssid_5m: messages of one stage and action of one ssid in five minutes */
    public static final class Ssid {
        public final Date bucketTime;
        public final String stage;
        public final int ssid;
        public final String action;
        public long cnt;

        public Ssid(Date bucketTime, String stage, int ssid, String action) {
            this.bucketTime = bucketTime;
            this.stage = stage;
            this.ssid = ssid;
            this.action = action;
        }

        public String sortKey() {
            return stage + "\u0001" + String.format("%010d", ssid) + "\u0001" + action + "\u0001"
                    + String.format("%015d", bucketTime.getTime());
        }
    }

    /** gw_metric_alert */
    public static final class Alert {
        public long ts;
        public String module;
        public String alert;
        public String metric;
        public Double value;
        public Double threshold;
        public String raw;
    }

    /** gw_metric_gap */
    public static final class Gap {
        public String file;
        public String module;
        public long gapFrom;
        public long gapTo;
        public String reason;
    }

    /** gw_metric_agent: the last heartbeat of a host */
    public static final class Agent {
        public String host;
        public Date lastSeen;
        public String version;
        public long lagBytes;
        public int outboxWindows;
        public boolean retrying;
        public String lastError;
        public long skippedKvLines;
        public long badLines;
        public String heartbeat;
    }

    /** gw_metric_dirty: a changed bucket and the mark it had when read */
    public static final class Dirty {
        public Date bucketTime;
        public long marked;
    }

    /** a metric of a module in one bucket of gw_metric_1m / 5m / 1h (or a day of gw_metric_1h), as stored */
    public static final class Point {
        public Date bucket;
        public String module;
        public String metric;
        public int kind;
        public double s;
        public long n;
        public double mx;
        public Double p50;
        public Double p95;
        public Double p99;
    }

    /** messages of one ssid and action in one bucket of gw_ssid_* */
    public static final class SsidPoint {
        public Date bucket;
        public String stage;
        public int ssid;
        public String action;
        public long cnt;
    }

    /** the last window of a module */
    public static final class LastWindow {
        public String module;
        public String node;
        public long ts;
    }

    /** a name (metric or ssid) and its total, for the top N */
    public static final class Total {
        public String name;
        public double total;
    }

    /** gw_metric_alert as read */
    public static final class AlertRow {
        public long ts;
        public String module;
        public String alert;
        public String metric;
        public Double value;
        public Double threshold;
        public String host;
    }

    /** gw_metric_agent as read */
    public static final class AgentRow {
        public String host;
        public Date lastSeen;
        public String version;
        public long lagBytes;
        public int outboxWindows;
        public boolean retrying;
        public String lastError;
        public String heartbeat;
    }
}
