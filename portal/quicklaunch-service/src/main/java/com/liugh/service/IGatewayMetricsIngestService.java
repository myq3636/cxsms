package com.liugh.service;

import com.alibaba.fastjson.JSONObject;

/**
 * 网关指标的接收（docs/designs/2026-11-25-gateway-metrics-chart-design.md Decisions 4）：
 * gw-metrics-agent 推来的一批窗口、告警和心跳写进 gw_metric_* 表。
 */
public interface IGatewayMetricsIngestService {

    /** 一批（已验过签名、已解压）在一个事务里写入；返回 accepted（新窗口数）和 duplicated（已有的窗口数） */
    IngestResult recordBatch(String host, JSONObject batch);

    final class IngestResult {
        public final int accepted;
        public final int duplicated;
        public final int alerts;

        public IngestResult(int accepted, int duplicated, int alerts) {
            this.accepted = accepted;
            this.duplicated = duplicated;
            this.alerts = alerts;
        }

        public String toJson() {
            return "{\"accepted\":" + accepted + ",\"duplicated\":" + duplicated + "}";
        }
    }
}
