package com.cdagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 引导管理员配置，仅 dev / 试点环境显式开启。
 */
@ConfigurationProperties("cdagent.bootstrap")
public record BootstrapProperties(
    boolean enabled,
    String tenantCode,
    String adminUsername,
    String adminPassword
) {
}
