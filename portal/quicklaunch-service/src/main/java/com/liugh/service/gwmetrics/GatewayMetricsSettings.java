package com.liugh.service.gwmetrics;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * gw.metrics.* (docs/designs/2026-11-25-gateway-metrics-chart-design.md Decisions 4):
 * <ul>
 * <li>gw.metrics.ingest.enabled (true): false answers 503, the agents retry later</li>
 * <li>gw.metrics.agents: one host:secret a gateway host (the agent.host and agent.secret of its gw-metrics-agent), as
 * many as there are hosts, comma separated (a long list may go on several lines with a trailing backslash); a host not
 * in it gets 401</li>
 * <li>gw.metrics.cluster (default): the gateway cluster the windows belong to</li>
 * <li>gw.metrics.ingest.max-body-mb (64): a larger batch, gzipped or not, gets 413 (the agent halves it)</li>
 * <li>gw.metrics.roles (1,2,5): the AdminInfo.role (the userType of the menus) that may open the charts</li>
 * <li>gw.metrics.rollup.enabled (true): the rollup and cleanup task of this Portal; with several Portals one is
 * enough (both doing it is harmless: the rollup rewrites, the cleanup deletes the same)</li>
 * <li>gw.metrics.retention.*-days: 1m 3, 5m 35, 1h 400, ssid-5m 15, ssid-1h 90, ssid-1d 730, window 8, alert 90</li>
 * </ul>
 */
@Component
public class GatewayMetricsSettings {
    @Value("${gw.metrics.ingest.enabled:true}")
    private boolean ingestEnabled;
    @Value("${gw.metrics.agents:}")
    private String agents;
    @Value("${gw.metrics.cluster:default}")
    private String cluster;
    @Value("${gw.metrics.ingest.max-body-mb:64}")
    private int maxBodyMb;

    @Value("${gw.metrics.roles:1,2,5}")
    private String roles;
    @Value("${gw.metrics.rollup.enabled:true}")
    private boolean rollupEnabled;
    @Value("${gw.metrics.retention.1m-days:3}")
    private int keep1m;
    @Value("${gw.metrics.retention.5m-days:35}")
    private int keep5m;
    @Value("${gw.metrics.retention.1h-days:400}")
    private int keep1h;
    @Value("${gw.metrics.retention.ssid-5m-days:15}")
    private int keepSsid5m;
    @Value("${gw.metrics.retention.ssid-1h-days:90}")
    private int keepSsid1h;
    @Value("${gw.metrics.retention.ssid-1d-days:730}")
    private int keepSsid1d;
    @Value("${gw.metrics.retention.window-days:8}")
    private int keepWindow;
    @Value("${gw.metrics.retention.alert-days:90}")
    private int keepAlert;

    private volatile Map<String, byte[]> secrets;

    public GatewayMetricsSettings() {
    }

    /** for the tests */
    public GatewayMetricsSettings(boolean ingestEnabled, String agents, String cluster, int maxBodyMb) {
        this.ingestEnabled = ingestEnabled;
        this.agents = agents;
        this.cluster = cluster;
        this.maxBodyMb = maxBodyMb;
        this.roles = "1,2,5";
        this.rollupEnabled = true;
        this.keep1m = 3;
        this.keep5m = 35;
        this.keep1h = 400;
        this.keepSsid5m = 15;
        this.keepSsid1h = 90;
        this.keepSsid1d = 730;
        this.keepWindow = 8;
        this.keepAlert = 90;
    }

    public boolean roleAllowed(Integer role) {
        if (role == null) {
            return false;
        }
        for (String r : (roles == null ? "" : roles).split(",")) {
            if (r.trim().equals(String.valueOf(role))) {
                return true;
            }
        }
        return false;
    }

    public boolean isRollupEnabled() {
        return rollupEnabled;
    }

    /** days to keep, by table: gw_metric_1m ... gw_ssid_1d, gw_metric_window, gw_metric_alert */
    public int keepDays(String table) {
        switch (table) {
            case "gw_metric_1m": return Math.max(1, keep1m);
            case "gw_metric_5m": return Math.max(1, keep5m);
            case "gw_metric_1h": return Math.max(1, keep1h);
            case "gw_ssid_5m": return Math.max(1, keepSsid5m);
            case "gw_ssid_1h": return Math.max(1, keepSsid1h);
            case "gw_ssid_1d": return Math.max(1, keepSsid1d);
            case "gw_metric_window": return Math.max(1, keepWindow);
            case "gw_metric_alert": return Math.max(1, keepAlert);
            default: throw new IllegalArgumentException(table);
        }
    }

    public boolean isIngestEnabled() {
        return ingestEnabled;
    }

    public String getCluster() {
        return cluster == null || cluster.trim().isEmpty() ? "default" : cluster.trim();
    }

    public long getMaxBodyBytes() {
        return Math.max(1, maxBodyMb) * 1024L * 1024L;
    }

    /** the hosts of gw.metrics.agents: each should have an agent sending */
    public java.util.Set<String> hosts() {
        Map<String, byte[]> m = secrets;
        if (m == null) {
            m = parse(agents);
            secrets = m;
        }
        return new java.util.TreeSet<String>(m.keySet());
    }

    /** the secret of the host, null when it is not configured */
    public byte[] secretOf(String host) {
        if (host == null) {
            return null;
        }
        Map<String, byte[]> m = secrets;
        if (m == null) {
            m = parse(agents);
            secrets = m;
        }
        return m.get(host.trim());
    }

    static Map<String, byte[]> parse(String csv) {
        Map<String, byte[]> m = new HashMap<String, byte[]>();
        if (csv != null) {
            for (String item : csv.split(",")) {
                int i = item.indexOf(':');
                if (i > 0 && i < item.length() - 1) {
                    m.put(item.substring(0, i).trim(), item.substring(i + 1).trim().getBytes(StandardCharsets.UTF_8));
                }
            }
        }
        return Collections.unmodifiableMap(m);
    }
}
