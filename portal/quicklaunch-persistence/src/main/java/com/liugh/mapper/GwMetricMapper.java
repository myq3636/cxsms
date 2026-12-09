package com.liugh.mapper;

import java.util.Collection;
import java.util.Date;
import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.liugh.entity.gwmetrics.GwRows;

/**
 * 网关指标的写入（db/2026-11-25-gateway-metrics.sql，docs/designs/2026-11-25-gateway-metrics-chart-design.md Decisions 4）。
 * 多行语句，调用方每次不超过 500 行，并按主键顺序排好（多个采集程序同时写同一行时按同一顺序加锁）。
 */
public interface GwMetricMapper {

    /** INSERT IGNORE：已有的窗口不变，新插入的记上本批的 token */
    int insertWindows(@Param("cluster") String cluster, @Param("token") String token,
            @Param("receivedAt") Date receivedAt, @Param("rows") Collection<GwRows.WindowKey> rows);

    /** 本批新插入的窗口 */
    List<GwRows.WindowKey> selectWindowsOfToken(@Param("cluster") String cluster, @Param("token") String token);

    int upsertMetrics1m(@Param("cluster") String cluster, @Param("rows") List<GwRows.Metric> rows);

    int upsertSsid5m(@Param("cluster") String cluster, @Param("rows") List<GwRows.Ssid> rows);

    /** tbl：哪张表的桶变了（gw_metric_1m、gw_metric_5m、gw_ssid_5m、gw_ssid_1h）；marked：每次变化取一个新值 */
    int insertDirty(@Param("cluster") String cluster, @Param("tbl") String tbl, @Param("buckets") Collection<Date> buckets,
            @Param("marked") long marked);

    int insertAlerts(@Param("cluster") String cluster, @Param("host") String host, @Param("rows") List<GwRows.Alert> rows);

    int insertGaps(@Param("cluster") String cluster, @Param("host") String host, @Param("reportedAt") Date reportedAt,
            @Param("rows") List<GwRows.Gap> rows);

    int upsertAgent(@Param("cluster") String cluster, @Param("a") GwRows.Agent agent);
}
