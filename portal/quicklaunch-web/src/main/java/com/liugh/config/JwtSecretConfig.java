package com.liugh.config;

import javax.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import com.liugh.util.JWTUtil;

/**
 * jwt.secret (at least 32 characters, random) for the token signatures (docs/Portal安全与性能改造说明.md S1). Without it
 * a random one each start: the tokens of before a restart are not accepted, everyone logs in again.
 */
@Configuration
public class JwtSecretConfig {
    private static final Logger logger = LoggerFactory.getLogger(JwtSecretConfig.class);

    @Value("${jwt.secret:}")
    private String secret;

    @PostConstruct
    public void apply() {
        if (!JWTUtil.isServerSecretConfigured(secret)) {
            logger.warn("jwt.secret not set (or shorter than 32): a random one for this run, the tokens end at the next restart");
        }
        JWTUtil.setServerSecret(secret);
    }
}
