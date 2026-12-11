package com.cdagent.aggregate;

import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;
import com.cdagent.toolgateway.ToolContext;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 汇总请求：租户、范围、指标口径与时间窗口均来自服务端已裁决上下文。
 * 指标必须同租户、同口径版本，避免一次结果混用多个版本。
 */
public record AggregationRequest(
    ToolContext context,
    String table,
    List<MetricDefinition> metrics,
    LocalDate from,
    LocalDate to,
    int pageSize
) {

    private static final int MAX_PAGE_SIZE = 500;

    public AggregationRequest {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(context.scope(), "scope");
        if (table == null || table.isBlank()) {
            throw new IllegalArgumentException("table must not be blank");
        }
        if (metrics == null || metrics.isEmpty()) {
            throw new IllegalArgumentException("metrics must not be empty");
        }
        metrics = List.copyOf(metrics);
        String version = metrics.get(0).version();
        for (MetricDefinition metric : metrics) {
            if (!context.tenantId().equals(metric.tenantId())) {
                throw new IllegalArgumentException("metric tenant mismatch: " + metric.code());
            }
            if (version == null || !version.equals(metric.version())) {
                throw new IllegalArgumentException("metrics must share one version: " + metric.code());
            }
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("from must not be after to");
        }
        if (pageSize <= 0) {
            pageSize = 100;
        }
        if (pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("pageSize must be <= " + MAX_PAGE_SIZE);
        }
    }

    public AggregationRequest(ToolContext context, String table, List<MetricDefinition> metrics,
                              LocalDate from, LocalDate to) {
        this(context, table, metrics, from, to, 100);
    }

    public ScopeContext scope() {
        return context.scope();
    }

    public String metricVersion() {
        return metrics.get(0).version();
    }
}
