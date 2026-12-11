package com.liugh.service;

import java.util.Map;

/**
 * 网关性能监控和客户 / 通道监控两个页面的查询（docs/designs/2026-11-25-gateway-metrics-chart-design.md Surface 接口）。
 * 返回的 Map 直接作为 ResponseModel 的 data，格式与现有 /chart/monitorSubmit 一样：timeList 加若干条 series。
 */
public interface IGatewayMetricsQueryService {

    /** 一张系统图：panel（throughput、failure、flow、backlog、pending、lag、e2e、vendorRtt、vendorDr、consumer、redisOp、dbOp、resource） */
    Map<String, Object> series(String panel, String period, String moduleType, String module, String rssid, String stat);

    /** 某个时间点按模块拆开 */
    Map<String, Object> detail(String panel, String time, String period, String stat);

    /** 模块概览表和采集程序状态 */
    Map<String, Object> overview();

    Map<String, Object> alerts(String period, String moduleType, String module);

    /** 最近 7 天出现过的模块，按类型分组 */
    Map<String, Object> modules();

    /** 客户（view=customer）或通道（view=channel）的一张图；ssid 为空时是全部之和；unit=count 或 tps */
    Map<String, Object> ssidSeries(String view, String panel, Integer ssid, String period, String unit);

    /** 前 N 个客户或通道：stage 加 action（逗号分隔，多个相加） */
    Map<String, Object> ssidTop(String view, String stage, String actions, String period, int n, String unit);

    /** 最近 7 天出现过的客户或通道 ssid */
    Map<String, Object> ssids(String view);

    /** the DR results of the customers (outdr) or the channels (indr) in the period, a row per ssid (docs/DR结果监控设计.md) */
    Map<String, Object> drTable(String view, String period);
}
