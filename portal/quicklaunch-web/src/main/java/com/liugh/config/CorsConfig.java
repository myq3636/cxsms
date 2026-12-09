package com.liugh.config;

import javax.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import com.liugh.shiro.CorsSupport;

/**
 * The sites allowed to call Portal from their pages (cors.allowed-origins), docs/Portal安全与性能改造说明.md S8.
 * Empty (the default): none, only the pages of Portal's own address. The headers are written by CorsSupport.
 * Before: a CorsFilter whose configuration ("*" with credentials) was never registered, so it did nothing, while
 * JWTFilter wrote back any Origin.
 */
@Configuration
public class CorsConfig {
    private static final Logger logger = LoggerFactory.getLogger(CorsConfig.class);

    @Value("${cors.allowed-origins:}")
    private String allowedOrigins;

    @PostConstruct
    public void init() {
        CorsSupport.setAllowedOrigins(allowedOrigins);
        if (CorsSupport.allowsAny()) {
            logger.warn("cors.allowed-origins=*: the pages of every site may call Portal");
        } else if (CorsSupport.allowedOrigins().isEmpty()) {
            logger.info("cors.allowed-origins empty: no cross-site calls (the pages of Portal's own address only)");
        } else {
            logger.info("cross-site calls from {}", CorsSupport.allowedOrigins());
        }
    }
}
