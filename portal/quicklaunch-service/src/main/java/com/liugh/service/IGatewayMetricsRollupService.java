package com.liugh.service;

import java.util.Date;
import java.util.Set;

import com.liugh.service.gwmetrics.GatewayMetricsTables;

/**
 * 网关指标的汇总与清理（docs/designs/2026-11-25-gateway-metrics-chart-design.md Decisions 5），由
 * GatewayMetricsRollupTask 调用。processStep 一个事务处理一个汇总步骤的一批 dirty 桶。
 */
public interface IGatewayMetricsRollupService {

    /** 一批 dirty 桶（最多 limit 个）：目标桶重算、标记下一步、删除仍是读到时的 dirty 行；返回处理的 dirty 行数 */
    int processStep(GatewayMetricsTables.Step step, int limit);

    /** 删除 table 里早于 cutoff 的行，每次 limit 行，返回删除的行数（调用方循环到 0） */
    int deleteOlder(String table, Date cutoff, int limit);

    /** 本次汇总涉及的目标桶，测试用 */
    Set<Date> targetsOf(GatewayMetricsTables.Step step, Iterable<Date> dirtyBuckets);
}
