package com.liugh.service.impl;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.liugh.entity.gwmetrics.GwRows;
import com.liugh.mapper.GwMetricMapper;
import com.liugh.mapper.GwMetricQueryMapper;
import com.liugh.service.IGatewayMetricsRollupService;
import com.liugh.service.gwmetrics.GatewayMetricsSettings;
import com.liugh.service.gwmetrics.GatewayMetricsTables;

/**
 * The rollup (Decisions 5): a dirty bucket of the source names the destination bucket holding it, which is rewritten
 * from all its source buckets (INSERT ... SELECT ... ON DUPLICATE KEY UPDATE: running it again gives the same). The
 * destination bucket is then marked dirty for the next step, and the dirty rows read are deleted only if their mark did
 * not change meanwhile (a batch ingested during the rollup keeps its row for the next round). processStep runs in one
 * transaction (TransactionalConfig: process*).
 */
@Service
public class GatewayMetricsRollupServiceImpl implements IGatewayMetricsRollupService {
    private static final SecureRandom MARKS = new SecureRandom();

    @Autowired
    private GwMetricQueryMapper query;
    @Autowired
    private GwMetricMapper mapper;
    @Autowired
    private GatewayMetricsSettings settings;

    @Override
    public int processStep(GatewayMetricsTables.Step step, int limit) {
        String cluster = settings.getCluster();
        List<GwRows.Dirty> dirty = query.selectDirty(cluster, step.src, limit);
        if (dirty.isEmpty()) {
            return 0;
        }
        List<Date> buckets = new ArrayList<Date>();
        for (GwRows.Dirty d : dirty) {
            buckets.add(d.bucketTime);
        }
        Set<Date> targets = targetsOf(step, buckets);
        for (Date t : targets) {
            Date to = GatewayMetricsTables.end(t, step.size);
            if (step.metrics) {
                query.rollupMetrics(cluster, step.src, step.dst, t, to);
            } else {
                query.rollupSsid(cluster, step.src, step.dst, t, to);
            }
        }
        if (step.next != null) {
            mapper.insertDirty(cluster, step.next, new ArrayList<Date>(targets), MARKS.nextLong());
        }
        for (GwRows.Dirty d : dirty) {
            query.deleteDirty(cluster, step.src, d.bucketTime, d.marked);
        }
        return dirty.size();
    }

    @Override
    public Set<Date> targetsOf(GatewayMetricsTables.Step step, Iterable<Date> dirtyBuckets) {
        Set<Date> t = new TreeSet<Date>();
        for (Date b : dirtyBuckets) {
            t.add(GatewayMetricsTables.floor(b, step.size));
        }
        return t;
    }

    @Override
    public int deleteOlder(String table, Date cutoff, int limit) {
        if ("gw_metric_alert".equals(table)) {
            return query.deleteAlertsOlder(cutoff.getTime(), limit);
        }
        String column;
        if ("gw_metric_window".equals(table)) {
            column = "received_at";
        } else if ("gw_metric_gap".equals(table)) {
            column = "reported_at";
        } else if ("gw_metric_dirty".equals(table) || GatewayMetricsTables.known(table)) {
            column = "bucket_time";
        } else {
            throw new IllegalArgumentException("not a gw metrics table: " + table);
        }
        return query.deleteOlder(table, column, cutoff, limit);
    }
}
