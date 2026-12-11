package com.liugh.controller;

import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.liugh.annotation.CurrentUser;
import com.liugh.config.ResponseHelper;
import com.liugh.config.ResponseModel;
import com.liugh.entity.AdminInfo;
import com.liugh.service.IGatewayMetricsQueryService;
import com.liugh.service.gwmetrics.GatewayMetricsSettings;

/**
 * The queries of the pages 网关性能监控 (monitor-chart-gateway.html) and 客户/通道监控 (monitor-chart-gateway-ssid.html),
 * docs/designs/2026-11-25-gateway-metrics-chart-design.md Surface. Logged in, and only the roles of gw.metrics.roles
 * (the userType of the menus that show them). Same answer as /chart/monitorSubmit: data = timeList + series.
 */
@RestController
@RequestMapping("/admin")
public class GatewayMetricsController {

    @Autowired
    private IGatewayMetricsQueryService queryService;
    @Autowired
    private GatewayMetricsSettings settings;

    private ResponseModel<Object> denied(AdminInfo admin) {
        if (admin == null || !settings.roleAllowed(admin.getRole())) {
            return ResponseHelper.errorSimpleResponse("无权查看网关监控");
        }
        return null;
    }

    private ResponseModel<Object> answer(AdminInfo admin, java.util.function.Supplier<Map<String, Object>> q) {
        ResponseModel<Object> no = denied(admin);
        if (no != null) {
            return no;
        }
        try {
            return ResponseHelper.buildSuccessfulResponseModel((Object) q.get());
        } catch (IllegalArgumentException e) {
            return ResponseHelper.validationFailure(e.getMessage());
        }
    }

    @GetMapping("/chart/gwMetrics/series")
    public ResponseModel<Object> series(@CurrentUser AdminInfo admin,
            @RequestParam(name = "panel") String panel,
            @RequestParam(name = "period", defaultValue = "3h", required = false) String period,
            @RequestParam(name = "moduleType", required = false) String moduleType,
            @RequestParam(name = "module", required = false) String module,
            @RequestParam(name = "rssid", required = false) String rssid,
            @RequestParam(name = "stat", defaultValue = "p95", required = false) String stat) {
        return answer(admin, () -> queryService.series(panel, period, moduleType, module, rssid, stat));
    }

    @GetMapping("/chart/gwMetrics/detail")
    public ResponseModel<Object> detail(@CurrentUser AdminInfo admin,
            @RequestParam(name = "panel") String panel,
            @RequestParam(name = "time") String time,
            @RequestParam(name = "period", defaultValue = "3h", required = false) String period,
            @RequestParam(name = "stat", defaultValue = "p95", required = false) String stat) {
        return answer(admin, () -> queryService.detail(panel, time, period, stat));
    }

    @GetMapping("/chart/gwMetrics/overview")
    public ResponseModel<Object> overview(@CurrentUser AdminInfo admin) {
        return answer(admin, () -> queryService.overview());
    }

    @GetMapping("/chart/gwMetrics/alerts")
    public ResponseModel<Object> alerts(@CurrentUser AdminInfo admin,
            @RequestParam(name = "period", defaultValue = "24h", required = false) String period,
            @RequestParam(name = "moduleType", required = false) String moduleType,
            @RequestParam(name = "module", required = false) String module) {
        return answer(admin, () -> queryService.alerts(period, moduleType, module));
    }

    @GetMapping("/chart/gwMetrics/modules")
    public ResponseModel<Object> modules(@CurrentUser AdminInfo admin) {
        return answer(admin, () -> queryService.modules());
    }

    @GetMapping("/chart/gwSsid/series")
    public ResponseModel<Object> ssidSeries(@CurrentUser AdminInfo admin,
            @RequestParam(name = "view", defaultValue = "customer", required = false) String view,
            @RequestParam(name = "panel") String panel,
            @RequestParam(name = "ssid", required = false) Integer ssid,
            @RequestParam(name = "period", defaultValue = "3h", required = false) String period,
            @RequestParam(name = "unit", defaultValue = "count", required = false) String unit) {
        return answer(admin, () -> queryService.ssidSeries(view, panel, ssid, period, unit));
    }

    @GetMapping("/chart/gwSsid/top")
    public ResponseModel<Object> ssidTop(@CurrentUser AdminInfo admin,
            @RequestParam(name = "view", defaultValue = "customer", required = false) String view,
            @RequestParam(name = "stage") String stage,
            @RequestParam(name = "action") String action,
            @RequestParam(name = "period", defaultValue = "3h", required = false) String period,
            @RequestParam(name = "n", defaultValue = "10", required = false) int n,
            @RequestParam(name = "unit", defaultValue = "count", required = false) String unit) {
        return answer(admin, () -> queryService.ssidTop(view, stage, action, period, n, unit));
    }

    @GetMapping("/chart/gwSsid/drTable")
    public ResponseModel<Object> drTable(@CurrentUser AdminInfo admin,
            @RequestParam(name = "view", defaultValue = "customer", required = false) String view,
            @RequestParam(name = "period", defaultValue = "1d", required = false) String period) {
        return answer(admin, () -> queryService.drTable(view, period));
    }

    @GetMapping("/chart/gwSsid/ssids")
    public ResponseModel<Object> ssids(@CurrentUser AdminInfo admin,
            @RequestParam(name = "view", defaultValue = "customer", required = false) String view) {
        return answer(admin, () -> queryService.ssids(view));
    }
}
