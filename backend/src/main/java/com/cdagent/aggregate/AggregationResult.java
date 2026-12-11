package com.cdagent.aggregate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 汇总结果：维度值、指标值、行数、口径版本、数据时间、范围快照、截断与部分数据标记。
 * 空范围返回 0 行与空分组，不表示全量。
 */
public record AggregationResult(
    String table,
    List<Group> groups,
    Group total,
    int sourceRows,
    int includedRows,
    int invalidRows,
    int dateFilteredRows,
    int scopeFilteredRows,
    int caliberFilteredRows,
    String metricVersion,
    OffsetDateTime dataTime,
    ScopeSnapshot scope,
    boolean truncated,
    boolean partial,
    List<String> warnings,
    long durationMs
) {

    public AggregationResult {
        groups = List.copyOf(groups);
        warnings = List.copyOf(warnings);
    }

    /**
     * 一组维度的指标值；rows 是该组纳入汇总的明细行数，metrics 按指标编码取值。
     * 分母为 0 的比例类指标保留 null，表示“结果为空”，不补 0。
     */
    public record Group(Map<String, String> dimensions, Map<String, BigDecimal> metrics, int rows) {
        public Group {
            dimensions = Collections.unmodifiableMap(new LinkedHashMap<>(dimensions));
            metrics = Collections.unmodifiableMap(new LinkedHashMap<>(metrics));
        }
    }

    /**
     * 范围快照：结果只覆盖这些门店与品类，空集合表示无数据。
     */
    public record ScopeSnapshot(List<String> stores, List<String> categories) {
        public ScopeSnapshot {
            stores = List.copyOf(stores);
            categories = List.copyOf(categories);
        }
    }
}
