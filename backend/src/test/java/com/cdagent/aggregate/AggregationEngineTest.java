package com.cdagent.aggregate;

import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;
import com.cdagent.toolgateway.ToolContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 本地汇总：合计 = 明细之和、退货扣除、无效行排除、空范围无数据、范围外二次过滤、分组零差异。
 */
class AggregationEngineTest {

    private static final String VERSION = "2026.12-provisional";
    private static final ScopeContext FULL_SCOPE = scope(List.of("A01", "A02"), List.of("C01", "C02"));

    private final AggregationEngine engine = new AggregationEngine();
    private List<Map<String, Object>> sampleRows;

    @BeforeEach
    void loadFixture() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/aggregate/retail-sample.json")) {
            assertNotNull(input, "fixture aggregate/retail-sample.json must exist");
            sampleRows = new ObjectMapper().readValue(input,
                new TypeReference<List<Map<String, Object>>>() {
                });
        }
        assertEquals(14, sampleRows.size());
    }

    @Test
    void totalsEqualSumOfDetailRows() {
        AggregationResult result = engine.aggregate(request(FULL_SCOPE, retailMetrics()), fixed(sampleRows));

        assertDecimal("8", metric(result.total(), "retail_quantity"));
        assertDecimal("310", metric(result.total(), "retail_amount"));
        assertDecimal("570", metric(result.total(), "tag_amount"));
        assertDecimal("54.39", metric(result.total(), "discount_rate"));
        assertDecimal("62", metric(result.total(), "avg_ticket"));

        assertEquals(14, result.sourceRows());
        assertEquals(6, result.includedRows());
        assertEquals(result.includedRows(), result.total().rows());
        assertEquals("2026.12-provisional", result.metricVersion());
        assertEquals(List.of("A01", "A02"), result.scope().stores());
        assertEquals(List.of("C01", "C02"), result.scope().categories());
        assertFalse(result.truncated());
        assertFalse(result.partial());
        assertNotNull(result.dataTime());
    }

    @Test
    void returnRowsAreDeductedAndInvalidRowsExcluded() {
        AggregationResult result = engine.aggregate(request(FULL_SCOPE, retailMetrics()), fixed(sampleRows));

        // R03 是退货行：QTY 1、金额 80 全部扣减；R06 停用、R07 赠品均不进入口径。
        assertDecimal("2", metric(group(result, "A01", "C01"), "retail_quantity"));
        assertDecimal("120", metric(group(result, "A01", "C01"), "retail_amount"));
        assertEquals(3, group(result, "A01", "C01").rows());

        assertEquals(2, result.caliberFilteredRows());
        assertEquals(3, result.invalidRows());
        assertEquals(1, result.dateFilteredRows());
    }

    @Test
    void outOfScopeRowsAreFilteredEvenWhenPresentInSource() {
        AggregationResult result = engine.aggregate(request(FULL_SCOPE, retailMetrics()), fixed(sampleRows));

        assertEquals(2, result.scopeFilteredRows());
        assertEquals(4, result.groups().size());
        assertTrue(result.groups().stream()
            .noneMatch(group -> group.dimensions().get("store").equals("A09")
                || group.dimensions().get("category").equals("C09")));
        // 范围外两行各 100 件 / 10000 元，若未二次过滤会显著推高合计。
        assertDecimal("8", metric(result.total(), "retail_quantity"));
        assertDecimal("310", metric(result.total(), "retail_amount"));
    }

    @Test
    void emptyScopeReturnsNoRowsWithoutFetching() {
        AtomicInteger fetches = new AtomicInteger();
        AggregationRequest request = request(scope(List.of(), List.of("C01")), retailMetrics());
        ErpRowSource source = ignored -> {
            fetches.incrementAndGet();
            return ErpRowSource.RowBatch.fixed(sampleRows);
        };

        AggregationResult result = engine.aggregate(request, source);

        assertEquals(0, fetches.get());
        assertEquals(0, result.sourceRows());
        assertEquals(0, result.includedRows());
        assertTrue(result.groups().isEmpty());
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("空范围")));
    }

    @Test
    void groupsMatchManualSampleWithZeroDifference() {
        AggregationResult result = engine.aggregate(request(FULL_SCOPE, retailMetrics()), fixed(sampleRows));

        assertGroup(result, "A01", "C01", "2", "120", "350", "34.29", "60", 3);
        assertGroup(result, "A01", "C02", "3", "45", "60", "75.00", "45", 1);
        assertGroup(result, "A02", "C01", "1", "90", "100", "90.00", "90", 1);
        assertGroup(result, "A02", "C02", "2", "55", "60", "91.67", "55", 1);

        BigDecimal quantitySum = result.groups().stream()
            .map(group -> metric(group, "retail_quantity"))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertDecimal("8", quantitySum);
    }

    private static void assertGroup(AggregationResult result, String store, String category,
                                    String quantity, String amount, String tagAmount,
                                    String discountRate, String avgTicket, int rows) {
        AggregationResult.Group group = group(result, store, category);
        assertDecimal(quantity, metric(group, "retail_quantity"));
        assertDecimal(amount, metric(group, "retail_amount"));
        assertDecimal(tagAmount, metric(group, "tag_amount"));
        assertDecimal(discountRate, metric(group, "discount_rate"));
        assertDecimal(avgTicket, metric(group, "avg_ticket"));
        assertEquals(rows, group.rows());
    }

    private static BigDecimal metric(AggregationResult.Group group, String code) {
        BigDecimal value = group.metrics().get(code);
        assertNotNull(value, "metric " + code + " must be present");
        return value;
    }

    private static AggregationResult.Group group(AggregationResult result, String store, String category) {
        return result.groups().stream()
            .filter(group -> store.equals(group.dimensions().get("store"))
                && category.equals(group.dimensions().get("category")))
            .findFirst()
            .orElseThrow(() -> new AssertionError("missing group " + store + "/" + category));
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual.toPlainString());
    }

    private static AggregationRequest request(ScopeContext scope, List<MetricDefinition> metrics) {
        ToolContext context = new ToolContext(scope.tenantId(), UUID.randomUUID(),
            Set.of("analyst"), scope, "t6-test");
        return new AggregationRequest(context, "V_RETAIL", metrics,
            LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4));
    }

    private static ErpRowSource fixed(List<Map<String, Object>> rows) {
        return request -> ErpRowSource.RowBatch.fixed(rows);
    }

    private static List<MetricDefinition> retailMetrics() {
        return List.of(
            metric("retail_quantity", "零售数量", "quantity", 0),
            metric("retail_amount", "零售金额", "amount", 2),
            metric("tag_amount", "吊牌金额", "amount", 2),
            metric("discount_rate", "折扣率", "percent", 2),
            metric("avg_ticket", "客单价", "amount", 2));
    }

    private static MetricDefinition metric(String code, String name, String unit, int precision) {
        return new MetricDefinition(UUID.randomUUID(), tenantId(), code, name, List.of(), "t6 fixture",
            "fixture", Map.of(), List.of("day", "store", "category"), List.of(), List.of(),
            unit, precision, unit.equals("amount") ? "CNY" : null, "待定", VERSION,
            LocalDate.of(2026, 12, 1), "未对账", "t6");
    }

    private static ScopeContext scope(List<String> stores, List<String> categories) {
        Instant now = Instant.parse("2026-12-12T00:00:00Z");
        return new ScopeContext(tenantId(), UUID.randomUUID(), stores, categories, Map.of(),
            now, now.plusSeconds(3600), "t6-kid");
    }

    private static UUID tenantId() {
        return UUID.fromString("11111111-1111-1111-1111-111111111111");
    }
}
