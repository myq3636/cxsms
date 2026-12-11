package com.liugh.mapper;

import java.util.Collection;
import java.util.Date;
import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.liugh.entity.gwmetrics.GwRows;

/**
 * 网关指标的汇总、清理与查询（docs/designs/2026-11-25-gateway-metrics-chart-design.md Decisions 5、8，Surface 接口）。
 * 表名用 ${} 拼进 SQL，调用方只传固定的几个名字（GatewayMetricsTables）。
 */
public interface GwMetricQueryMapper {

    // ---------------------------------------------------------------- rollup

    List<GwRows.Dirty> selectDirty(@Param("cluster") String cluster, @Param("tbl") String tbl, @Param("limit") int limit);

    /** only when the mark is still the one read: a change meanwhile keeps the row */
    int deleteDirty(@Param("cluster") String cluster, @Param("tbl") String tbl, @Param("bucketTime") Date bucketTime,
            @Param("marked") long marked);

    /** dst's bucket [from, to) rewritten from src (gw_metric_1m -> 5m, 5m -> 1h) */
    int rollupMetrics(@Param("cluster") String cluster, @Param("src") String src, @Param("dst") String dst,
            @Param("from") Date from, @Param("to") Date to);

    /** gw_ssid_5m -> 1h, 1h -> 1d */
    int rollupSsid(@Param("cluster") String cluster, @Param("src") String src, @Param("dst") String dst,
            @Param("from") Date from, @Param("to") Date to);

    // ---------------------------------------------------------------- cleanup (batches of limit rows)

    int deleteOlder(@Param("table") String table, @Param("column") String column, @Param("cutoff") Date cutoff,
            @Param("limit") int limit);

    int deleteAlertsOlder(@Param("cutoffMs") long cutoffMs, @Param("limit") int limit);

    // ---------------------------------------------------------------- queries

    /** by bucket (or day), module and metric: the metrics named or starting with a prefix (LIKE, escaped) */
    List<GwRows.Point> selectPoints(@Param("table") String table, @Param("cluster") String cluster,
            @Param("from") Date from, @Param("to") Date to, @Param("names") Collection<String> names,
            @Param("likes") Collection<String> likes, @Param("modulePrefixes") Collection<String> modulePrefixes,
            @Param("module") String module, @Param("byDay") boolean byDay);

    /** the buckets (or days) in which the modules reported anything */
    List<Date> selectBuckets(@Param("table") String table, @Param("cluster") String cluster, @Param("from") Date from,
            @Param("to") Date to, @Param("modulePrefixes") Collection<String> modulePrefixes, @Param("module") String module,
            @Param("byDay") boolean byDay);

    /** module, metric and kind of the metrics named or starting with a prefix that were reported in [from, to) */
    List<GwRows.Point> selectSeenMetrics(@Param("table") String table, @Param("cluster") String cluster,
            @Param("from") Date from, @Param("to") Date to, @Param("names") Collection<String> names,
            @Param("likes") Collection<String> likes);

    /** the metrics starting with prefix, by total samples (v_n), for the top N channels */
    List<GwRows.Total> selectMetricTop(@Param("table") String table, @Param("cluster") String cluster,
            @Param("from") Date from, @Param("to") Date to, @Param("like") String like, @Param("n") int n);

    /** by bucket (or day), stage and action, summed over the ssids (or for one ssid) */
    List<GwRows.SsidPoint> selectSsidPoints(@Param("table") String table, @Param("cluster") String cluster,
            @Param("from") Date from, @Param("to") Date to, @Param("stages") Collection<String> stages,
            @Param("ssid") Integer ssid, @Param("byDay") boolean byDay);

    /** the ssids of a stage by their total of the actions */
    List<GwRows.Total> selectSsidTop(@Param("table") String table, @Param("cluster") String cluster,
            @Param("from") Date from, @Param("to") Date to, @Param("stage") String stage,
            @Param("actions") Collection<String> actions, @Param("n") int n);

    /** by bucket (or day) and ssid: the actions of a stage for the ssids given */
    List<GwRows.SsidPoint> selectSsidSeriesFor(@Param("table") String table, @Param("cluster") String cluster,
            @Param("from") Date from, @Param("to") Date to, @Param("stage") String stage,
            @Param("actions") Collection<String> actions, @Param("ssids") Collection<Integer> ssids,
            @Param("byDay") boolean byDay);

    /** by ssid and action: the totals of the actions of a stage (bucket not set) */
    List<GwRows.SsidPoint> selectSsidTotals(@Param("table") String table, @Param("cluster") String cluster,
            @Param("from") Date from, @Param("to") Date to, @Param("stage") String stage,
            @Param("actions") Collection<String> actions);

    /** the ssids seen in a stage (for the drop-down lists) */
    List<Integer> selectSsids(@Param("table") String table, @Param("cluster") String cluster, @Param("from") Date from,
            @Param("stages") Collection<String> stages);

    List<GwRows.LastWindow> selectLastWindows(@Param("cluster") String cluster, @Param("since") Date since);

    List<GwRows.AgentRow> selectAgents(@Param("cluster") String cluster);

    List<GwRows.AlertRow> selectAlerts(@Param("cluster") String cluster, @Param("fromMs") long fromMs,
            @Param("toMs") long toMs, @Param("modulePrefixes") Collection<String> modulePrefixes,
            @Param("module") String module, @Param("limit") int limit);
}
