package com.liugh.job;

import java.util.Calendar;
import java.util.Date;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.liugh.service.IGatewayMetricsRollupService;
import com.liugh.service.gwmetrics.GatewayMetricsSettings;
import com.liugh.service.gwmetrics.GatewayMetricsTables;

/**
 * The rollup and cleanup of the gateway metrics (Decisions 5), on a thread of its own: Portal's @Scheduled jobs share
 * one thread (docs/designs/2026-11-25-mysql-slow-query-hang-analysis.md F5), this one would delay them. Every 30 s the
 * dirty buckets of each step are rolled up, at most 20 batches of 200 a step and run; every day at 03:20 the rows past
 * gw.metrics.retention.* are deleted in batches of 5000. gw.metrics.rollup.enabled=false: not started (another Portal
 * does it).
 */
@Component
public class GatewayMetricsRollupTask {
    private static final Logger log = LoggerFactory.getLogger(GatewayMetricsRollupTask.class);
    static final int BATCH = 200;
    static final int MAX_BATCHES = 20;
    static final int DELETE_BATCH = 5000;

    @Autowired
    private IGatewayMetricsRollupService rollup;
    @Autowired
    private GatewayMetricsSettings settings;

    private ScheduledExecutorService exec;
    private volatile long lastCleanupDay = -1;

    @PostConstruct
    public void start() {
        if (!settings.isRollupEnabled()) {
            log.info("gw metrics rollup off (gw.metrics.rollup.enabled=false)");
            return;
        }
        exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "gw-metrics-rollup");
            t.setDaemon(true);
            return t;
        });
        exec.scheduleWithFixedDelay(this::runSafe, 30, 30, TimeUnit.SECONDS);
    }

    @PreDestroy
    public void stop() {
        if (exec != null) {
            exec.shutdownNow();
        }
    }

    private void runSafe() {
        try {
            rollupOnce();
            Calendar c = Calendar.getInstance();
            long day = c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR);
            boolean due = c.get(Calendar.HOUR_OF_DAY) > 3 || (c.get(Calendar.HOUR_OF_DAY) == 3 && c.get(Calendar.MINUTE) >= 20);
            if (due && day != lastCleanupDay) {
                lastCleanupDay = day;
                cleanup(new Date());
            }
        } catch (Exception e) {
            log.error("gw metrics rollup: {}", e.toString(), e);
        }
    }

    /** every step in order (a step marks the next one), each until no dirty rows are left or MAX_BATCHES */
    public int rollupOnce() {
        int total = 0;
        for (GatewayMetricsTables.Step step : GatewayMetricsTables.Step.values()) {
            for (int i = 0; i < MAX_BATCHES; i++) {
                int n = rollup.processStep(step, BATCH);
                total += n;
                if (n < BATCH) {
                    break;
                }
            }
        }
        return total;
    }

    public void cleanup(Date now) {
        long t0 = System.currentTimeMillis();
        long deleted = 0;
        String[] tables = { "gw_metric_1m", "gw_metric_5m", "gw_metric_1h", "gw_ssid_5m", "gw_ssid_1h", "gw_ssid_1d",
                "gw_metric_window", "gw_metric_alert" };
        for (String t : tables) {
            deleted += deleteAll(t, new Date(now.getTime() - settings.keepDays(t) * GatewayMetricsTables.DAY));
        }
        // dirty rows of buckets nothing keeps any more, gaps as long as the alerts
        deleted += deleteAll("gw_metric_dirty", new Date(now.getTime() - settings.keepDays("gw_metric_1h") * GatewayMetricsTables.DAY));
        deleted += deleteAll("gw_metric_gap", new Date(now.getTime() - settings.keepDays("gw_metric_alert") * GatewayMetricsTables.DAY));
        log.info("gw metrics cleanup: {} rows deleted in {} ms", deleted, System.currentTimeMillis() - t0);
    }

    private long deleteAll(String table, Date cutoff) {
        long n = 0;
        for (int d; (d = rollup.deleteOlder(table, cutoff, DELETE_BATCH)) > 0;) {
            n += d;
            if (d < DELETE_BATCH) {
                break;
            }
        }
        return n;
    }
}
