package com.cdagent.guard;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 查询护栏配置，默认值对应设计 10.2。非法值回落到默认值，避免启动即不可用；
 * 生产实际阈值需在目标环境压测后确认。
 */
@ConfigurationProperties("cdagent.guard")
public record QueryGuardProperties(
    int maxRows,
    long maxBytes,
    Duration toolTimeout,
    Duration turnTimeout,
    int tenantConcurrency,
    int userConcurrency,
    int pageSize
) {

    public static final int DEFAULT_MAX_ROWS = 200_000;
    public static final long DEFAULT_MAX_BYTES = 104_857_600L;
    public static final Duration DEFAULT_TOOL_TIMEOUT = Duration.ofSeconds(60);
    public static final Duration DEFAULT_TURN_TIMEOUT = Duration.ofMinutes(10);
    public static final int DEFAULT_TENANT_CONCURRENCY = 10;
    public static final int DEFAULT_USER_CONCURRENCY = 2;
    public static final int DEFAULT_PAGE_SIZE = 100;

    public QueryGuardProperties {
        maxRows = maxRows <= 0 ? DEFAULT_MAX_ROWS : maxRows;
        maxBytes = maxBytes <= 0 ? DEFAULT_MAX_BYTES : maxBytes;
        toolTimeout = toolTimeout == null || toolTimeout.isNegative() || toolTimeout.isZero()
            ? DEFAULT_TOOL_TIMEOUT : toolTimeout;
        turnTimeout = turnTimeout == null || turnTimeout.isNegative() || turnTimeout.isZero()
            ? DEFAULT_TURN_TIMEOUT : turnTimeout;
        tenantConcurrency = tenantConcurrency <= 0 ? DEFAULT_TENANT_CONCURRENCY : tenantConcurrency;
        userConcurrency = userConcurrency <= 0 ? DEFAULT_USER_CONCURRENCY : userConcurrency;
        pageSize = pageSize <= 0 ? DEFAULT_PAGE_SIZE : pageSize;
    }

    public static QueryGuardProperties defaults() {
        return new QueryGuardProperties(DEFAULT_MAX_ROWS, DEFAULT_MAX_BYTES, DEFAULT_TOOL_TIMEOUT,
            DEFAULT_TURN_TIMEOUT, DEFAULT_TENANT_CONCURRENCY, DEFAULT_USER_CONCURRENCY, DEFAULT_PAGE_SIZE);
    }
}
