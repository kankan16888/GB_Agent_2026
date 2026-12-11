package com.cdagent.aggregate;

import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * 本地汇总引擎：明细行 → 规范化 → 范围二次过滤 → 口径过滤 → 分组 → 指标计算 → 校验 → 输出。
 *
 * 约束：
 * - 空范围 = 无数据，直接返回 0 行，不请求来源；
 * - 范围以服务端会话为准，即使来源返回范围外明细也必须二次过滤；
 * - 业务数字只来自明细与确定性计算，空值/异常值记入 invalidRows 并告警，不推算补全；
 * - 合计必须等于分组之和，校验失败直接阻断，不输出可疑结果。
 */
public final class AggregationEngine {

    private final RowNormalizer normalizer = new RowNormalizer();

    public AggregationResult aggregate(AggregationRequest request, ErpRowSource source) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(source, "source");
        MetricCalculator.requireSupported(request.metrics());

        long begin = System.nanoTime();
        ScopeContext scope = request.scope();
        if (scope.stores().isEmpty() || scope.categories().isEmpty()) {
            return empty(request, begin);
        }

        ErpRowSource.RowBatch batch = source.load(request);
        Map<GroupKey, Accumulator> grouped = new TreeMap<>(
            Comparator.comparing(GroupKey::store).thenComparing(GroupKey::category));
        Accumulator totalAccumulator = new Accumulator();

        int invalidRows = 0;
        int dateFilteredRows = 0;
        int scopeFilteredRows = 0;
        int caliberFilteredRows = 0;
        int returnRows = 0;

        for (Map<String, Object> raw : batch.rows()) {
            RowNormalizer.Outcome outcome = normalizer.normalize(raw);
            if (!outcome.valid()) {
                invalidRows++;
                continue;
            }
            RowNormalizer.NormalizedRow row = outcome.row();
            if (outOfDateRange(row, request)) {
                dateFilteredRows++;
                continue;
            }
            if (!scope.stores().contains(row.store()) || !scope.categories().contains(row.category())) {
                scopeFilteredRows++;
                continue;
            }
            if (!row.active() || (row.type() != 1 && row.type() != 2)) {
                caliberFilteredRows++;
                continue;
            }
            grouped.computeIfAbsent(new GroupKey(row.store(), row.category()), key -> new Accumulator())
                .add(row);
            totalAccumulator.add(row);
            if (row.type() == 2) {
                returnRows++;
            }
        }

        List<AggregationResult.Group> groups = new ArrayList<>();
        List<MetricCalculator.Totals> groupTotals = new ArrayList<>();
        int includedRows = 0;
        for (Map.Entry<GroupKey, Accumulator> entry : grouped.entrySet()) {
            Accumulator accumulator = entry.getValue();
            MetricCalculator.Totals totals = accumulator.totals();
            groupTotals.add(totals);
            includedRows += accumulator.rows();

            Map<String, String> dimensions = new LinkedHashMap<>();
            dimensions.put("store", entry.getKey().store());
            dimensions.put("category", entry.getKey().category());
            groups.add(new AggregationResult.Group(dimensions,
                computeMetrics(request.metrics(), totals), accumulator.rows()));
        }

        MetricCalculator.Totals totals = totalAccumulator.totals();
        validate(groupTotals, totals, includedRows, totalAccumulator.rows());

        List<String> warnings = new ArrayList<>();
        if (invalidRows > 0) {
            warnings.add("排除 " + invalidRows + " 行异常明细（字段缺失或非法数值），未推算补全");
        }
        if (returnRows > 0) {
            warnings.add("含 " + returnRows + " 行退货：零售数量/金额按口径扣减，吊牌金额按登记公式原样求和（符号待客户确认）");
        }
        if (batch.truncated()) {
            warnings.add("来源结果被截断，汇总非全量");
        }
        if (batch.partial()) {
            warnings.add("来源存在部分失败，汇总不完整");
        }
        if (includedRows == 0) {
            warnings.add("无符合范围与口径的明细");
        }

        long durationMs = (System.nanoTime() - begin) / 1_000_000;
        return new AggregationResult(
            request.table(),
            groups,
            new AggregationResult.Group(Map.of("store", "ALL", "category", "ALL"),
                computeMetrics(request.metrics(), totals), includedRows),
            batch.rows().size(),
            includedRows,
            invalidRows,
            dateFilteredRows,
            scopeFilteredRows,
            caliberFilteredRows,
            request.metricVersion(),
            batch.dataTime(),
            snapshot(scope),
            batch.truncated(),
            batch.partial(),
            warnings,
            durationMs);
    }

    private static AggregationResult empty(AggregationRequest request, long begin) {
        MetricCalculator.Totals zero = MetricCalculator.Totals.zero();
        return new AggregationResult(
            request.table(),
            List.of(),
            new AggregationResult.Group(Map.of("store", "ALL", "category", "ALL"),
                computeMetrics(request.metrics(), zero), 0),
            0,
            0,
            0,
            0,
            0,
            0,
            request.metricVersion(),
            OffsetDateTime.now(),
            snapshot(request.scope()),
            false,
            false,
            List.of("空范围：无数据，未请求 ERP"),
            (System.nanoTime() - begin) / 1_000_000);
    }

    private static Map<String, BigDecimal> computeMetrics(List<MetricDefinition> metrics,
                                                          MetricCalculator.Totals totals) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        for (MetricDefinition metric : metrics) {
            values.put(metric.code(), MetricCalculator.compute(metric, totals));
        }
        return values;
    }

    private static AggregationResult.ScopeSnapshot snapshot(ScopeContext scope) {
        return new AggregationResult.ScopeSnapshot(scope.stores(), scope.categories());
    }

    private static boolean outOfDateRange(RowNormalizer.NormalizedRow row, AggregationRequest request) {
        return (request.from() != null && row.businessDate().isBefore(request.from()))
            || (request.to() != null && row.businessDate().isAfter(request.to()));
    }

    /**
     * 校验合计 = 明细之和、分组行数之和 = 纳入行数；只校验可加指标，比例类不参与求和。
     */
    private static void validate(List<MetricCalculator.Totals> groupTotals,
                                 MetricCalculator.Totals total, int includedRows, int totalRows) {
        if (includedRows != totalRows) {
            throw new AggregationValidationException(
                "group rows " + includedRows + " != included rows " + totalRows);
        }
        requireEqual("retail_quantity", sum(groupTotals, MetricCalculator.Totals::retailQuantity),
            total.retailQuantity());
        requireEqual("retail_amount", sum(groupTotals, MetricCalculator.Totals::retailAmount),
            total.retailAmount());
        requireEqual("tag_amount", sum(groupTotals, MetricCalculator.Totals::tagAmount),
            total.tagAmount());
    }

    private static BigDecimal sum(List<MetricCalculator.Totals> totals,
                                  java.util.function.Function<MetricCalculator.Totals, BigDecimal> getter) {
        return totals.stream().map(getter).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static void requireEqual(String metric, BigDecimal groupSum, BigDecimal total) {
        if (groupSum.compareTo(total) != 0) {
            throw new AggregationValidationException("metric " + metric + ": groups " + groupSum
                + " != total " + total);
        }
    }

    private record GroupKey(String store, String category) {
    }

    /**
     * 单组累加器：退货行按口径取负，吊牌金额按登记公式求和（退货符号待客户确认）。
     */
    private static final class Accumulator {

        private BigDecimal retailQuantity = BigDecimal.ZERO;
        private BigDecimal retailAmount = BigDecimal.ZERO;
        private BigDecimal tagAmount = BigDecimal.ZERO;
        private final Set<String> tickets = new HashSet<>();
        private int rows;

        void add(RowNormalizer.NormalizedRow row) {
            BigDecimal sign = row.type() == 2 ? BigDecimal.valueOf(-1) : BigDecimal.ONE;
            retailQuantity = retailQuantity.add(row.quantity().multiply(sign));
            retailAmount = retailAmount.add(row.actualAmount().multiply(sign));
            tagAmount = tagAmount.add(row.listAmount());
            if (row.ticketId() != null) {
                tickets.add(row.ticketId());
            }
            rows++;
        }

        int rows() {
            return rows;
        }

        MetricCalculator.Totals totals() {
            return new MetricCalculator.Totals(retailQuantity, retailAmount, tagAmount, tickets.size());
        }
    }

    public static class AggregationValidationException extends RuntimeException {
        public AggregationValidationException(String message) {
            super("汇总校验失败：" + message);
        }
    }
}
