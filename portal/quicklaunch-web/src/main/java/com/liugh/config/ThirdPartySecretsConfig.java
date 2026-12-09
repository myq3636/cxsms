package com.liugh.config;

import javax.annotation.PostConstruct;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import com.liugh.service.util.ThirdPartyLoginHelper;

/**
 * The secrets of ThirdPartyLoginHelper (static, no Spring) from the configuration at start, instead of in the code
 * (docs/Portal纳入git说明.md): cm.template.token, the CM product token of queryCMTemplate.
 */
@Configuration
public class ThirdPartySecretsConfig {
    @Value("${cm.template.token:}")
    private String cmTemplateToken;

    @PostConstruct
    public void apply() {
        ThirdPartyLoginHelper.setCmTemplateToken(cmTemplateToken);
    }
}
