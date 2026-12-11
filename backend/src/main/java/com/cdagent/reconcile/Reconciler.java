package com.cdagent.reconcile;

import com.cdagent.aggregate.AggregationEngine;
import com.cdagent.aggregate.AggregationRequest;
import com.cdagent.aggregate.AggregationResult;
import com.cdagent.aggregate.ErpRowSource;
import com.cdagent.metric.MetricDefinition;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 三级对账：L1 总量、L2 门店 × 品类 × 日期分组、L3 单据抽样逐行。
 * 平台值统一由 {@link AggregationEngine} 按相同口径重算，避免对账逻辑与汇总逻辑漂移；
 * 基准由文件或客户报表提供，缺失时由入口记 BLOCKED，不得伪造通过。
 */
public final class Reconciler {

    private static final List<String> DOCUMENT_FIELDS = List.of(
        "M_RETAIL_ID", "RETAIL_ID", "DOCUMENT_ID", "BILL_NO");

    private final AggregationEngine engine;

    public Reconciler() {
        this(new AggregationEngine());
    }

    Reconciler(AggregationEngine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    public ReconciliationReport reconcile(Request request) {
        Objects.requireNonNull(request, "request");
        AggregationResult overall = engine.aggregate(request.platform(), request.source());

        List<ReconciliationReport.Level> levels = List.of(
            reconcileTotal(request, overall),
            reconcileGroups(request),
            reconcileDocuments(request));

        return new ReconciliationReport(request.baselineL1().source(),
            request.platform().metricVersion(), OffsetDateTime.now(), levels);
    }

    private ReconciliationReport.Level reconcileTotal(Request request, AggregationResult overall) {
        Map<String, BigDecimal> platform = overall.total().metrics();
        List<ReconciliationReport.Difference> differences = new ArrayList<>();
        int compared = 0;
        for (Map.Entry<String, BigDecimal> baseline : sorted(request.baselineL1().metrics()).entrySet()) {
            MetricDefinition metric = requireMetric(request, baseline.getKey());
            BigDecimal expected = scale(baseline.getValue(), metric.precision());
            BigDecimal actual = scale(platform.get(baseline.getKey()), metric.precision());
            compared++;
            if (!equal(expected, actual)) {
                differences.add(difference("ALL", Map.of(), baseline.getKey(), expected, actual));
            }
        }
        return new ReconciliationReport.Level("L1", differences.isEmpty(), compared, differences);
    }

    private ReconciliationReport.Level reconcileGroups(Request request) {
        List<ReconciliationReport.Difference> differences = new ArrayList<>();
        Map<LocalDate, AggregationResult> byDate = new HashMap<>();
        int compared = 0;
        for (BaselineL2 baseline : request.baselineL2()) {
            AggregationResult result = byDate.computeIfAbsent(baseline.date(),
                date -> engine.aggregate(copyWithDates(request.platform(), date, date), request.source()));
            Map<String, BigDecimal> platform = groupMetrics(result, baseline.store(), baseline.category());

            Map<String, String> dimensions = new LinkedHashMap<>();
            dimensions.put("store", baseline.store());
            dimensions.put("category", baseline.category());
            dimensions.put("date", baseline.date().toString());
            String key = baseline.store() + "/" + baseline.category() + "/" + baseline.date();

            for (Map.Entry<String, BigDecimal> entry : sorted(baseline.metrics()).entrySet()) {
                MetricDefinition metric = requireMetric(request, entry.getKey());
                BigDecimal expected = scale(entry.getValue(), metric.precision());
                BigDecimal actual = scale(platform.get(entry.getKey()), metric.precision());
                compared++;
                if (!equal(expected, actual)) {
                    differences.add(difference(key, dimensions, entry.getKey(), expected, actual));
                }
            }
        }
        return new ReconciliationReport.Level("L2", differences.isEmpty(), compared, differences);
    }

    private ReconciliationReport.Level reconcileDocuments(Request request) {
        List<ReconciliationReport.Difference> differences = new ArrayList<>();
        int compared = 0;
        for (BaselineL3 baseline : request.baselineL3()) {
            AggregationResult result = engine.aggregate(
                copyWithDates(request.platform(), baseline.date(), baseline.date()),
                documentSource(request.source(), baseline.document()));
            Map<String, BigDecimal> platform = groupMetrics(result, baseline.store(), baseline.category());

            Map<String, String> dimensions = new LinkedHashMap<>();
            dimensions.put("store", baseline.store());
            dimensions.put("category", baseline.category());
            dimensions.put("date", baseline.date().toString());
            dimensions.put("document", baseline.document());
            String key = baseline.store() + "/" + baseline.category() + "/"
                + baseline.date() + "/" + baseline.document();

            for (Map.Entry<String, BigDecimal> entry : sorted(baseline.metrics()).entrySet()) {
                MetricDefinition metric = requireMetric(request, entry.getKey());
                BigDecimal expected = scale(entry.getValue(), metric.precision());
                BigDecimal actual = scale(platform.get(entry.getKey()), metric.precision());
                compared++;
                if (!equal(expected, actual)) {
                    differences.add(difference(key, dimensions, entry.getKey(), expected, actual));
                }
            }
        }
        return new ReconciliationReport.Level("L3", differences.isEmpty(), compared, differences);
    }

    private static AggregationResult.Group group(AggregationResult result, String store, String category) {
        return result.groups().stream()
            .filter(candidate -> store.equals(candidate.dimensions().get("store"))
                && category.equals(candidate.dimensions().get("category")))
            .findFirst()
            .orElse(null);
    }

    private static Map<String, BigDecimal> groupMetrics(AggregationResult result, String store, String category) {
        AggregationResult.Group group = group(result, store, category);
        return group == null ? Map.of() : group.metrics();
    }

    /**
     * L3 按单据抽样：只保留该单据的明细行，再交给引擎按同一口径汇总。
     */
    private static ErpRowSource documentSource(ErpRowSource source, String document) {
        return request -> {
            ErpRowSource.RowBatch batch = source.load(request);
            List<Map<String, Object>> rows = batch.rows().stream()
                .filter(row -> document.equals(documentOf(row)))
                .toList();
            return new ErpRowSource.RowBatch(rows, batch.truncated(), batch.partial(), batch.dataTime());
        };
    }

    private static String documentOf(Map<String, Object> row) {
        if (row == null) {
            return null;
        }
        for (String field : DOCUMENT_FIELDS) {
            if (row.containsKey(field)) {
                return text(row.get(field));
            }
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            for (String field : DOCUMENT_FIELDS) {
                if (field.equalsIgnoreCase(entry.getKey().trim())) {
                    return text(entry.getValue());
                }
            }
        }
        return null;
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static AggregationRequest copyWithDates(AggregationRequest request, LocalDate from, LocalDate to) {
        return new AggregationRequest(request.context(), request.table(), request.metrics(),
            from, to, request.pageSize());
    }

    private static MetricDefinition requireMetric(Request request, String code) {
        return request.platform().metrics().stream()
            .filter(metric -> metric.code().equals(code))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("基准指标未在平台口径中登记: " + code));
    }

    private static Map<String, BigDecimal> sorted(Map<String, BigDecimal> metrics) {
        return new TreeMap<>(metrics == null ? Map.of() : metrics);
    }

    private static BigDecimal scale(BigDecimal value, int precision) {
        return value == null ? null : value.setScale(precision, RoundingMode.HALF_UP);
    }

    private static boolean equal(BigDecimal baseline, BigDecimal platform) {
        if (baseline == null || platform == null) {
            return baseline == platform;
        }
        return baseline.compareTo(platform) == 0;
    }

    private static ReconciliationReport.Difference difference(String key, Map<String, String> dimensions,
                                                               String metric, BigDecimal baseline,
                                                               BigDecimal platform) {
        BigDecimal delta = baseline == null || platform == null ? null : platform.subtract(baseline);
        return new ReconciliationReport.Difference(key, dimensions, metric, baseline, platform, delta, "");
    }

    /**
     * 对账输入：平台请求与来源、三级基准。基准文件缺失由入口判断并记 BLOCKED。
     */
    public record Request(
        AggregationRequest platform,
        ErpRowSource source,
        BaselineL1 baselineL1,
        List<BaselineL2> baselineL2,
        List<BaselineL3> baselineL3
    ) {
        public Request {
            Objects.requireNonNull(platform, "platform");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(baselineL1, "baselineL1");
            baselineL2 = baselineL2 == null ? List.of() : List.copyOf(baselineL2);
            baselineL3 = baselineL3 == null ? List.of() : List.copyOf(baselineL3);
        }
    }

    public record BaselineL1(String source, Map<String, BigDecimal> metrics) {
        public BaselineL1 {
            Objects.requireNonNull(source, "source");
            metrics = metrics == null ? Map.of() : Map.copyOf(metrics);
        }
    }

    public record BaselineL2(String store, String category, LocalDate date, Map<String, BigDecimal> metrics) {
        public BaselineL2 {
            Objects.requireNonNull(store, "store");
            Objects.requireNonNull(category, "category");
            Objects.requireNonNull(date, "date");
            metrics = metrics == null ? Map.of() : Map.copyOf(metrics);
        }
    }

    public record BaselineL3(String store, String category, LocalDate date, String document,
                             Map<String, BigDecimal> metrics) {
        public BaselineL3 {
            Objects.requireNonNull(store, "store");
            Objects.requireNonNull(category, "category");
            Objects.requireNonNull(date, "date");
            if (document == null || document.isBlank()) {
                throw new IllegalArgumentException("document must not be blank");
            }
            metrics = metrics == null ? Map.of() : Map.copyOf(metrics);
        }
    }
}
