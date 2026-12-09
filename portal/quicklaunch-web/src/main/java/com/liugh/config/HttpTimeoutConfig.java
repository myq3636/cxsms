package com.liugh.config;

import javax.annotation.PostConstruct;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import com.liugh.util.HttpUtil;

/**
 * http.monitor.timeout-ms (default 15000) for HttpUtil.getForMonitor(): the monitor charts' calls to the backend monitor
 * service fail after it instead of holding a request thread for 5 minutes (docs/Portal止损改造说明.md 第 3 项).
 */
@Configuration
public class HttpTimeoutConfig {
    @Value("${http.monitor.timeout-ms:15000}")
    private int monitorTimeoutMs;

    @PostConstruct
    public void apply() {
        HttpUtil.setMonitorTimeoutMs(monitorTimeoutMs);
    }
}
