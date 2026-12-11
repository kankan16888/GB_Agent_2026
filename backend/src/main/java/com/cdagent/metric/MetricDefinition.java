package com.cdagent.metric;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 指标口径定义，对应 metric_definition 一行；同一 code 的不同 version 是独立快照。
 */
public record MetricDefinition(
    UUID id,
    UUID tenantId,
    String code,
    String name,
    List<String> aliases,
    String definition,
    String formula,
    Map<String, String> source,
    List<String> grain,
    List<String> filters,
    List<String> exclusions,
    String unit,
    int precision,
    String currency,
    String owner,
    String version,
    LocalDate effectiveFrom,
    String reconciliation,
    String notes
) {
}
