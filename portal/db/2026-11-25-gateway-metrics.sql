-- Gateway metrics (docs/designs/2026-11-25-gateway-metrics-chart-design.md, Decisions 4-7): the windows posted by
-- gw-metrics-agent (gateway repository tools/gw-metrics-agent) to POST /api/v1/gw/metrics/ingest.
-- InnoDB throughout (row locks: several agents write at the same time, the rollups and queries read meanwhile).
-- Times: bucket_time is the start of the bucket (local time of the Portal JVM), ts columns are epoch milliseconds.

-- one row a window taken: the dedupe of resent and backfilled windows (kept 8 days, one more than the gateway logs)
CREATE TABLE IF NOT EXISTS gw_metric_window (
  cluster      VARCHAR(32)  NOT NULL,
  module       VARCHAR(64)  NOT NULL,
  node         VARCHAR(16)  NOT NULL,
  ts           BIGINT       NOT NULL,
  token        CHAR(32)     NOT NULL COMMENT 'the batch that inserted it: tells the new windows of a batch from the ones already there',
  received_at  DATETIME     NOT NULL,
  PRIMARY KEY (cluster, module, node, ts),
  KEY idx_gw_metric_window_token (token),
  KEY idx_gw_metric_window_received (received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- system metrics by module and minute; gw_metric_5m / gw_metric_1h: the same, rolled up (Decisions 5)
-- kind 1 counter: v_sum = count (tps x window), v_n = seconds covered, v_max = the highest window tps
-- kind 2 gauge:   v_sum = sum, v_n = samples, v_max = max
-- kind 3 timer:   v_sum = avg x count, v_n = count, v_max = max, p50_sum = p50 x count, p95 / p99 = the highest
CREATE TABLE IF NOT EXISTS gw_metric_1m (
  cluster      VARCHAR(32)  NOT NULL,
  bucket_time  DATETIME     NOT NULL,
  module       VARCHAR(64)  NOT NULL,
  metric       VARCHAR(160) NOT NULL,
  kind         TINYINT      NOT NULL,
  v_sum        DOUBLE       NOT NULL DEFAULT 0,
  v_n          BIGINT       NOT NULL DEFAULT 0,
  v_max        DOUBLE       NOT NULL DEFAULT 0,
  p50_sum      DOUBLE       NULL,
  p95          DOUBLE       NULL,
  p99          DOUBLE       NULL,
  PRIMARY KEY (cluster, metric, module, bucket_time),
  KEY idx_gw_metric_1m_bucket (bucket_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS gw_metric_5m LIKE gw_metric_1m;
CREATE TABLE IF NOT EXISTS gw_metric_1h LIKE gw_metric_1m;

-- the counts by customer / channel ([METRICS-SSID]), messages a bucket, summed over the modules
CREATE TABLE IF NOT EXISTS gw_ssid_5m (
  cluster      VARCHAR(32)  NOT NULL,
  bucket_time  DATETIME     NOT NULL,
  stage        VARCHAR(16)  NOT NULL COMMENT 'insubmit, outsubmit, indr, outdr',
  ssid         INT          NOT NULL,
  action       VARCHAR(48)  NOT NULL,
  cnt          BIGINT       NOT NULL DEFAULT 0,
  PRIMARY KEY (cluster, stage, ssid, action, bucket_time),
  KEY idx_gw_ssid_5m_top (cluster, stage, action, bucket_time),
  KEY idx_gw_ssid_5m_bucket (bucket_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS gw_ssid_1h LIKE gw_ssid_5m;
CREATE TABLE IF NOT EXISTS gw_ssid_1d LIKE gw_ssid_5m;

-- the buckets changed, for the rollup task (Decisions 5): gw_metric_1m and gw_ssid_5m by the ingest, gw_metric_5m and
-- gw_ssid_1h by the rollup itself; marked changes at every change, the rollup deletes a row only if it is still the
-- value it read (a change while it rolled up keeps the row for the next round)
CREATE TABLE IF NOT EXISTS gw_metric_dirty (
  cluster      VARCHAR(32)  NOT NULL,
  tbl          VARCHAR(32)  NOT NULL COMMENT 'the table whose bucket changed: gw_metric_1m, gw_metric_5m, gw_ssid_5m, gw_ssid_1h',
  bucket_time  DATETIME     NOT NULL,
  marked       BIGINT       NOT NULL DEFAULT 0,
  PRIMARY KEY (cluster, tbl, bucket_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- [METRICS-ALERT] of the gateway's main logs (kept 90 days)
CREATE TABLE IF NOT EXISTS gw_metric_alert (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  cluster      VARCHAR(32)  NOT NULL,
  ts           BIGINT       NOT NULL,
  module       VARCHAR(64)  NOT NULL,
  alert        VARCHAR(32)  NOT NULL,
  metric       VARCHAR(160) NOT NULL,
  value        DOUBLE       NULL,
  threshold    DOUBLE       NULL,
  host         VARCHAR(64)  NOT NULL,
  raw          VARCHAR(1000) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_gw_metric_alert (cluster, module, ts, metric),
  KEY idx_gw_metric_alert_ts (cluster, ts)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- periods an agent could not read (rolled files gone before they were read)
CREATE TABLE IF NOT EXISTS gw_metric_gap (
  cluster      VARCHAR(32)  NOT NULL,
  host         VARCHAR(64)  NOT NULL,
  file         VARCHAR(128) NOT NULL,
  gap_from     BIGINT       NOT NULL,
  gap_to       BIGINT       NOT NULL,
  module       VARCHAR(64)  NULL,
  reason       VARCHAR(200) NULL,
  reported_at  DATETIME     NOT NULL,
  PRIMARY KEY (cluster, host, file, gap_from)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- one row an agent: its last heartbeat (Decisions 9: "采集中断" when last_seen is old)
CREATE TABLE IF NOT EXISTS gw_metric_agent (
  cluster          VARCHAR(32)  NOT NULL,
  host             VARCHAR(64)  NOT NULL,
  last_seen        DATETIME     NOT NULL,
  version          VARCHAR(32)  NULL,
  lag_bytes        BIGINT       NOT NULL DEFAULT 0,
  outbox_windows   INT          NOT NULL DEFAULT 0,
  retrying         TINYINT      NOT NULL DEFAULT 0,
  last_error       VARCHAR(500) NULL,
  skipped_kv_lines BIGINT       NOT NULL DEFAULT 0,
  bad_lines        BIGINT       NOT NULL DEFAULT 0,
  heartbeat        MEDIUMTEXT   NULL COMMENT 'the whole heartbeat JSON (files, lag, held files ...)',
  PRIMARY KEY (cluster, host)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
