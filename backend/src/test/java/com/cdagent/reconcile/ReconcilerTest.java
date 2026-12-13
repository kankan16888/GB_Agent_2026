package com.cdagent.reconcile;

import com.cdagent.aggregate.AggregationRequest;
import com.cdagent.aggregate.ErpRowSource;
import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;
import com.cdagent.toolgateway.ToolContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 三级对账：夹具完全一致时 L1/L2/L3 全通过；注入 1 行差异后，
 * L1 报总量差异、L2 定位到门店/品类/日期组、L3 定位到具体单据行。
 */
class ReconcilerTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());
    private static final String VERSION = "2026.12-provisional";

    private final Reconciler reconciler = new Reconciler();
    private List<Map<String, Object>> platformRows;
    private Reconciler.BaselineL1 baselineL1;
    private List<Reconciler.BaselineL2> baselineL2;
    private List<Reconciler.BaselineL3> baselineL3;

    @BeforeEach
    void loadFixtures() throws Exception {
        platformRows = read("/aggregate/retail-sample.json",
            new TypeReference<List<Map<String, Object>>>() {
            });
        baselineL1 = read("/reconcile/baseline-l1.json", Reconciler.BaselineL1.class);
        baselineL2 = read("/reconcile/baseline-l2.json",
            new TypeReference<List<Reconciler.BaselineL2>>() {
            });
        baselineL3 = read("/reconcile/baseline-l3.json",
            new TypeReference<List<Reconciler.BaselineL3>>() {
            });
    }

    @Test
    void exactFixtureMatchesAllThreeLevels() {
        ReconciliationReport report = reconciler.reconcile(request(platformRows));

        assertTrue(report.passed(), "fixture baseline must reconcile");
        assertEquals("fixture-manual-v1", report.baselineSource());
        assertEquals(VERSION, report.metricVersion());
        assertNotNull(report.generatedAt());
        assertEquals(List.of("L1", "L2", "L3"),
            report.levels().stream().map(ReconciliationReport.Level::level).toList());

        assertEquals(3, level(report, "L1").compared());
        assertEquals(15, level(report, "L2").compared());
        assertEquals(15, level(report, "L3").compared());
        assertTrue(report.levels().stream().allMatch(level -> level.differences().isEmpty()));

        String json = report.toJson(MAPPER);
        assertTrue(json.contains("\"levels\""));
        assertTrue(json.contains("\"L1\""));
        assertTrue(json.contains("\"L3\""));
        assertTrue(report.toMarkdown().contains("三级对账报告"));
    }

    @Test
    void injectedRowDifferenceFailsL1AndLocatesL2GroupAndL3Row() {
        List<Map<String, Object>> modified = platformRows.stream()
            .map(row -> {
                Map<String, Object> copy = new LinkedHashMap<>(row);
                if ("R005".equals(copy.get("M_RETAIL_ID"))) {
                    copy.put("TOT_AMT_ACTUAL", 65);
                }
                return copy;
            })
            .toList();

        ReconciliationReport report = reconciler.reconcile(request(modified));

        assertFalse(report.passed());

        ReconciliationReport.Level l1 = level(report, "L1");
        assertFalse(l1.pass());
        ReconciliationReport.Difference total = difference(l1, "retail_amount");
        assertDecimal("310", total.baseline());
        assertDecimal("320", total.platform());
        assertDecimal("10", total.delta());

        ReconciliationReport.Level l2 = level(report, "L2");
        assertFalse(l2.pass());
        assertEquals(1, l2.differences().size());
        ReconciliationReport.Difference group = l2.differences().get(0);
        assertEquals("retail_amount", group.metric());
        assertEquals("A02", group.dimensions().get("store"));
        assertEquals("C02", group.dimensions().get("category"));
        assertEquals("2026-12-04", group.dimensions().get("date"));
        assertDecimal("55", group.baseline());
        assertDecimal("65", group.platform());
        assertDecimal("10", group.delta());

        ReconciliationReport.Level l3 = level(report, "L3");
        assertFalse(l3.pass());
        assertEquals(1, l3.differences().size());
        ReconciliationReport.Difference row = l3.differences().get(0);
        assertEquals("retail_amount", row.metric());
        assertEquals("R005", row.dimensions().get("document"));
        assertDecimal("55", row.baseline());
        assertDecimal("65", row.platform());
        assertDecimal("10", row.delta());

        assertEquals(0, l1.differences().stream()
            .filter(difference -> "retail_quantity".equals(difference.metric()))
            .count());
        assertTrue(report.toJson(MAPPER).contains("\"retail_amount\""));
        assertTrue(report.toMarkdown().contains("| A02/C02/2026-12-04/R005 |"));
    }

    private Reconciler.Request request(List<Map<String, Object>> rows) {
        Instant now = Instant.parse("2026-12-12T00:00:00Z");
        ScopeContext scope = new ScopeContext(tenantId(), UUID.randomUUID(),
            List.of("A01", "A02"), List.of("C01", "C02"), Map.of(),
            now, now.plusSeconds(3600), "t7-test");
        ToolContext context = new ToolContext(tenantId(), scope.userId(), Set.of("analyst"), scope, "t7-test");
        AggregationRequest platform = new AggregationRequest(context, "V_RETAIL", metrics(),
            LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4));
        return new Reconciler.Request(platform, source -> ErpRowSource.RowBatch.fixed(rows),
            baselineL1, baselineL2, baselineL3);
    }

    private static List<MetricDefinition> metrics() {
        return List.of(
            metric("retail_quantity", "零售数量", "quantity", 0),
            metric("retail_amount", "零售金额", "amount", 2),
            metric("tag_amount", "吊牌金额", "amount", 2));
    }

    private static MetricDefinition metric(String code, String name, String unit, int precision) {
        return new MetricDefinition(UUID.randomUUID(), tenantId(), code, name, List.of(), "t7 fixture",
            "fixture", Map.of(), List.of("day", "store", "category"), List.of(), List.of(),
            unit, precision, unit.equals("amount") ? "CNY" : null, "待定", VERSION,
            LocalDate.of(2026, 12, 1), "未对账", "t7");
    }

    private static ReconciliationReport.Level level(ReconciliationReport report, String name) {
        return report.levels().stream()
            .filter(level -> name.equals(level.level()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("missing level " + name));
    }

    private static ReconciliationReport.Difference difference(ReconciliationReport.Level level, String metric) {
        return level.differences().stream()
            .filter(difference -> metric.equals(difference.metric()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("missing difference for " + metric));
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual.toPlainString());
    }

    private <T> T read(String resource, Class<T> type) throws Exception {
        try (InputStream input = getClass().getResourceAsStream(resource)) {
            assertNotNull(input, "fixture " + resource + " must exist");
            return MAPPER.readValue(input, type);
        }
    }

    private <T> T read(String resource, TypeReference<T> type) throws Exception {
        try (InputStream input = getClass().getResourceAsStream(resource)) {
            assertNotNull(input, "fixture " + resource + " must exist");
            return MAPPER.readValue(input, type);
        }
    }

    private static UUID tenantId() {
        return UUID.fromString("11111111-1111-1111-1111-111111111111");
    }
}
