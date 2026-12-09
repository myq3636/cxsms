package com.liugh.service.impl;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.alibaba.fastjson.JSONObject;
import com.liugh.entity.gwmetrics.GwRows;
import com.liugh.mapper.GwMetricMapper;
import com.liugh.service.IGatewayMetricsIngestService;
import com.liugh.service.gwmetrics.GatewayMetricsSettings;
import com.liugh.service.gwmetrics.IngestRows;

/**
 * Writes one batch of gw-metrics-agent (Decisions 4 of docs/designs/2026-11-25-gateway-metrics-chart-design.md).
 * recordBatch runs in one transaction (TransactionalConfig: record*): the windows are inserted with this batch's token
 * (INSERT IGNORE), the ones carrying it are the new ones and only they are added to gw_metric_1m / gw_ssid_5m, so a
 * batch sent again (the agent retries after a timeout, or replays a file) is counted once. A concurrent insert of the
 * same window by another transaction makes this one wait on the key and then ignore it.
 */
@Service
public class GatewayMetricsIngestServiceImpl implements IGatewayMetricsIngestService {
    private static final Logger log = LoggerFactory.getLogger(GatewayMetricsIngestServiceImpl.class);
    static final int CHUNK = 500;
    private static final java.security.SecureRandom MARKS = new java.security.SecureRandom();

    @Autowired
    private GwMetricMapper mapper;
    @Autowired
    private GatewayMetricsSettings settings;

    @Override
    public IngestResult recordBatch(String host, JSONObject batch) {
        String cluster = settings.getCluster();
        Date now = new Date();
        IngestRows rows = IngestRows.parse(batch, host, now);
        Set<String> fresh = new HashSet<String>();
        if (rows.windowCount() > 0) {
            String token = UUID.randomUUID().toString().replace("-", "");
            for (List<GwRows.WindowKey> part : chunks(rows.windowKeys())) {
                mapper.insertWindows(cluster, token, now, part);
            }
            for (GwRows.WindowKey k : mapper.selectWindowsOfToken(cluster, token)) {
                fresh.add(k.key());
            }
        }
        IngestRows.Accumulated a = rows.forNew(fresh);
        for (List<GwRows.Metric> part : chunks(a.metrics)) {
            mapper.upsertMetrics1m(cluster, part);
        }
        for (List<GwRows.Ssid> part : chunks(a.ssids)) {
            mapper.upsertSsid5m(cluster, part);
        }
        dirty(cluster, "gw_metric_1m", a.metricBuckets);
        dirty(cluster, "gw_ssid_5m", a.ssidBuckets);
        for (List<GwRows.Alert> part : chunks(rows.alerts())) {
            mapper.insertAlerts(cluster, host, part);
        }
        for (List<GwRows.Gap> part : chunks(rows.gaps())) {
            mapper.insertGaps(cluster, host, now, part);
        }
        if (rows.agent() != null) {
            mapper.upsertAgent(cluster, rows.agent());
        }
        IngestResult r = new IngestResult(a.taken, rows.windowCount() - a.taken, rows.alerts().size());
        if (log.isDebugEnabled()) {
            log.debug("gw metrics from {}: {} windows ({} new), {} metric rows, {} ssid rows, {} alerts", host,
                    rows.windowCount(), a.taken, a.metrics.size(), a.ssids.size(), rows.alerts().size());
        }
        return r;
    }

    private void dirty(String cluster, String tbl, Collection<Date> buckets) {
        if (buckets.isEmpty()) {
            return;
        }
        long marked = MARKS.nextLong();
        for (List<Date> part : chunks(new ArrayList<Date>(buckets))) {
            mapper.insertDirty(cluster, tbl, part, marked);
        }
    }

    static <T> List<List<T>> chunks(List<T> all) {
        List<List<T>> out = new ArrayList<List<T>>();
        for (int i = 0; i < all.size(); i += CHUNK) {
            out.add(all.subList(i, Math.min(all.size(), i + CHUNK)));
        }
        return out;
    }
}
