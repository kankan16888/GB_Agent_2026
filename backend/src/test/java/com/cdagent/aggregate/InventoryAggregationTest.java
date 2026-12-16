package com.cdagent.aggregate;

import com.cdagent.inventory.InventoryBackCalculator;
import com.cdagent.inventory.InventoryFlowRow;
import com.cdagent.inventory.InventorySnapshotRow;
import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;
import com.cdagent.toolgateway.ToolContext;
import org.junit.jupiter.api.Test;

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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 库存 3 指标接入在线汇总链路（MetricCalculator / AggregationEngine）。
 * 口径 S2-B2-v1：按 CHANGEDATE 反算、条码行逐行保留 2 位后汇总、缺成本不补零、售罄率按当月口径。
 */
class InventoryAggregationTest {

    private static final String VERSION = "S2-B2-v1";
    private static final ScopeContext SCOPE = scope(List.of("A01"), List.of("C01", "C02", "C03", "C04"));
    private static final LocalDate FROM = LocalDate.of(2026, 12, 1);
    private static final LocalDate TO = LocalDate.of(2026, 12, 15);

    private final AggregationEngine engine = new AggregationEngine();

    @Test
    void closingInventoryAndAmountMatchAliasLevelBackCalculation() {
        InventorySource fixture = fixture();

        AggregationResult result = engine.aggregate(
            request(SCOPE, inventoryMetrics(), FROM, TO), null, fixture);

        // 范围外（门店 A02 / 大类 C09）被二次过滤，不进入分组与合计
        assertEquals(4, result.groups().size());
        assertGroup(result, "C01", "15", "132.02", 0);
        assertGroup(result, "C02", "-8", "-18.00", 0);
        assertGroup(result, "C03", "0", "0.00", 0);
        assertGroup(result, "C04", "0", "0.00", 0);

        assertDecimal("7", metric(result.total(), "closing_inventory_qty"));
        assertDecimal("114.02", metric(result.total(), "inventory_amount"));
        assertEquals(List.of("A01"), result.scope().stores());
        assertFalse(result.truncated());
        assertFalse(result.partial());
        assertTrue(result.warnings().stream().noneMatch(warning -> warning.contains("成本缺失")));
    }

    @Test
    void missingCostDoesNotZeroFillInventoryAmount() {
        List<InventorySnapshotRow> snapshot = List.of(
            snapshot("A01", "P1", "AL1", "C01", "2"),
            snapshot("A01", "P2", "AL2", "C02", "1"));
        Map<InventoryBackCalculator.ProductKey, String> categories = Map.of(
            key("A01", "P1"), "C01", key("A01", "P2"), "C02");
        Map<InventoryBackCalculator.ProductKey, BigDecimal> costs = Map.of(
            key("A01", "P1"), new BigDecimal("5"));
        InventorySource.InventoryBatch batch = InventorySource.InventoryBatch.fixed(
            snapshot, List.of(), categories, costs);

        AggregationResult result = engine.aggregate(
            request(SCOPE, inventoryMetrics(), FROM, TO), null, request -> batch);

        assertDecimal("2", metric(group(result, "C01"), "closing_inventory_qty"));
        assertDecimal("10.00", metric(group(result, "C01"), "inventory_amount"));
        assertDecimal("1", metric(group(result, "C02"), "closing_inventory_qty"));
        assertNull(group(result, "C02").metrics().get("inventory_amount"),
            "缺成本的组不得补零");
        assertDecimal("3", metric(result.total(), "closing_inventory_qty"));
        assertNull(result.total().metrics().get("inventory_amount"),
            "存在缺成本时合计金额不输出，不补零");
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("成本缺失")),
            "缺成本必须明确标注: " + result.warnings());
    }

    @Test
    void sellThroughRateCombinesNetRetailAndBackCalculatedClosing() {
        List<InventorySnapshotRow> snapshot = List.of(
            snapshot("A01", "P1", "AL1", "C01", "18"),
            snapshot("A01", "P2", "AL2", "C02", "-8"),
            snapshot("A01", "P3", "AL3", "C03", "0"),
            snapshot("A01", "P4", "AL4", "C04", "0"));
        List<InventoryFlowRow> flows = List.of(
            new InventoryFlowRow(LocalDate.of(2026, 12, 16), "A01", "P1", "AL1", new BigDecimal("3")));
        Map<InventoryBackCalculator.ProductKey, String> categories = Map.of(
            key("A01", "P1"), "C01", key("A01", "P2"), "C02",
            key("A01", "P3"), "C03", key("A01", "P4"), "C04");
        Map<InventoryBackCalculator.ProductKey, BigDecimal> costs = Map.of(
            key("A01", "P1"), BigDecimal.ONE, key("A01", "P2"), BigDecimal.ONE,
            key("A01", "P3"), BigDecimal.ONE, key("A01", "P4"), BigDecimal.ONE);
        InventorySource.InventoryBatch inventoryBatch =
            InventorySource.InventoryBatch.fixed(snapshot, flows, categories, costs);
        InventorySource inventory = request -> inventoryBatch;

        List<Map<String, Object>> retailRows = List.of(
            retail("A01", "C01", "20261205", 1, "10", "100", "90", "R1"),
            retail("A01", "C01", "20261206", 2, "2", "20", "18", "R2"),
            retail("A01", "C02", "20261205", 1, "4", "40", "36", "R3"),
            retail("A01", "C03", "20261205", 1, "5", "50", "45", "R4"));

        List<MetricDefinition> metrics = List.of(
            metric("sell_through_rate", "售罄率", "percent", 2),
            metric("closing_inventory_qty", "期末库存数量", "quantity", 0),
            metric("retail_quantity", "零售数量", "quantity", 0));

        AggregationResult result = engine.aggregate(
            request(SCOPE, metrics, FROM, TO), fixed(retailRows), inventory);

        AggregationResult.Group c01 = group(result, "C01");
        assertDecimal("15", metric(c01, "closing_inventory_qty"));
        assertDecimal("8", metric(c01, "retail_quantity"));
        assertDecimal("0.35", metric(c01, "sell_through_rate"));

        // 负库存按公式原样参与分母：4 / (4 + (-8)) = -1.00
        assertDecimal("-8", metric(group(result, "C02"), "closing_inventory_qty"));
        assertDecimal("-1.00", metric(group(result, "C02"), "sell_through_rate"));

        // 期末库存为 0 且有销售：100%（§6-4）
        assertDecimal("0", metric(group(result, "C03"), "closing_inventory_qty"));
        assertDecimal("1.00", metric(group(result, "C03"), "sell_through_rate"));

        // 分母为 0：显示 0（§6-3）
        assertDecimal("0", metric(group(result, "C04"), "closing_inventory_qty"));
        assertDecimal("0.00", metric(group(result, "C04"), "sell_through_rate"));

        // 合计：净零售 17，期末 7 → 17 / 24 = 0.71
        assertDecimal("17", metric(result.total(), "retail_quantity"));
        assertDecimal("7", metric(result.total(), "closing_inventory_qty"));
        assertDecimal("0.71", metric(result.total(), "sell_through_rate"));
    }

    @Test
    void inventoryMetricsRequireSourceAndClosingDate() {
        AggregationRequest withoutTo = request(SCOPE, inventoryMetrics(), FROM, null);

        IllegalArgumentException missingSource = assertThrows(IllegalArgumentException.class,
            () -> engine.aggregate(withoutTo, request -> ErpRowSource.RowBatch.fixed(List.of())));
        assertTrue(missingSource.getMessage().contains("库存"));

        IllegalArgumentException missingDate = assertThrows(IllegalArgumentException.class,
            () -> engine.aggregate(withoutTo, null, fixture()));
        assertTrue(missingDate.getMessage().contains("期末日期"), missingDate.getMessage());
    }

    @Test
    void mixedRetailAndInventoryMetricsShareGroups() {
        List<MetricDefinition> metrics = List.of(
            metric("retail_quantity", "零售数量", "quantity", 0),
            metric("retail_amount", "零售金额", "amount", 2),
            metric("tag_amount", "吊牌金额", "amount", 2),
            metric("closing_inventory_qty", "期末库存数量", "quantity", 0),
            metric("inventory_amount", "库存金额", "amount", 2),
            metric("sell_through_rate", "售罄率", "percent", 2));
        List<Map<String, Object>> retailRows = List.of(
            retail("A01", "C01", "20261205", 1, "2", "20", "18", "R1"));

        AggregationResult result = engine.aggregate(
            request(SCOPE, metrics, FROM, TO), fixed(retailRows), fixture());

        AggregationResult.Group c01 = group(result, "C01");
        assertDecimal("2", metric(c01, "retail_quantity"));
        assertDecimal("18.00", metric(c01, "retail_amount"));
        assertDecimal("20.00", metric(c01, "tag_amount"));
        assertDecimal("15", metric(c01, "closing_inventory_qty"));
        assertDecimal("132.02", metric(c01, "inventory_amount"));
        assertDecimal("0.12", metric(c01, "sell_through_rate"));
        assertEquals(1, c01.rows());

        AggregationResult.Group c02 = group(result, "C02");
        assertDecimal("0", metric(c02, "retail_quantity"));
        assertDecimal("-8", metric(c02, "closing_inventory_qty"));
        assertDecimal("0.00", metric(c02, "sell_through_rate"));
        assertEquals(0, c02.rows());

        assertDecimal("7", metric(result.total(), "closing_inventory_qty"));
        assertDecimal("114.02", metric(result.total(), "inventory_amount"));
        assertDecimal("0.22", metric(result.total(), "sell_through_rate"));
    }

    @Test
    void emptyScopeDoesNotFetchInventoryOrRetail() {
        AtomicInteger inventoryFetches = new AtomicInteger();
        AtomicInteger retailFetches = new AtomicInteger();
        ScopeContext emptyScope = scope(List.of(), List.of("C01"));
        InventorySource inventory = request -> {
            inventoryFetches.incrementAndGet();
            return fixtureBatch();
        };
        ErpRowSource retail = request -> {
            retailFetches.incrementAndGet();
            return ErpRowSource.RowBatch.fixed(List.of());
        };

        AggregationResult result = engine.aggregate(
            request(emptyScope, inventoryMetrics(), FROM, TO), retail, inventory);

        assertEquals(0, inventoryFetches.get());
        assertEquals(0, retailFetches.get());
        assertTrue(result.groups().isEmpty());
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("空范围")));
    }

    @Test
    void inventorySourcePartialAndTruncatedAreReported() {
        InventorySource.InventoryBatch fixture = fixtureBatch();
        InventorySource partial = request -> new InventorySource.InventoryBatch(
            fixture.snapshot(), fixture.flows(), fixture.categories(), fixture.unitCosts(),
            true, true, fixture.dataTime(), "inventory_page_failed");

        AggregationResult result = engine.aggregate(
            request(SCOPE, inventoryMetrics(), FROM, TO), null, partial);

        assertTrue(result.truncated());
        assertTrue(result.partial());
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("库存来源")));
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("inventory_page_failed")));
    }

    private static InventorySource fixture() {
        return request -> fixtureBatch();
    }

    private static InventorySource.InventoryBatch fixtureBatch() {
        List<InventorySnapshotRow> snapshot = List.of(
            snapshot("A01", "P1", "AL1", "C01", "10"),
            snapshot("A01", "P1", "AL2", "C01", "5"),
            snapshot("A01", "P6", "AL6A", "C01", "1"),
            snapshot("A01", "P6", "AL6B", "C01", "1"),
            snapshot("A01", "P2", "AL3", "C02", "-2"),
            snapshot("A01", "P7", "AL7", "C03", "0"),
            snapshot("A01", "P8", "AL8", "C04", "0"),
            snapshot("A02", "P4", "AL5", "C01", "100"),
            snapshot("A01", "P9", "AL9", "C09", "999"));
        List<InventoryFlowRow> flows = List.of(
            flow("2026-12-16", "A01", "P1", "AL1", "3"),
            flow("2026-12-15", "A01", "P1", "AL1", "2"),
            flow("2026-12-20", "A01", "P1", "AL1", "-1"),
            flow("2026-12-16", "A01", "P2", "AL3", "10"),
            flow("2026-12-16", "A01", "P5", "AL5B", "-4"),
            flow("2026-12-16", "A02", "P4", "AL5", "50"),
            flow("2026-12-16", "A01", "P9", "AL9", "77"));
        Map<InventoryBackCalculator.ProductKey, String> categories = Map.ofEntries(
            Map.entry(key("A01", "P1"), "C01"),
            Map.entry(key("A01", "P6"), "C01"),
            Map.entry(key("A01", "P2"), "C02"),
            Map.entry(key("A01", "P5"), "C02"),
            Map.entry(key("A01", "P7"), "C03"),
            Map.entry(key("A01", "P8"), "C04"),
            Map.entry(key("A02", "P4"), "C01"),
            Map.entry(key("A01", "P9"), "C09"));
        Map<InventoryBackCalculator.ProductKey, BigDecimal> costs = Map.of(
            key("A01", "P1"), new BigDecimal("10"),
            key("A01", "P6"), new BigDecimal("1.005"),
            key("A01", "P2"), new BigDecimal("2.5"),
            key("A01", "P5"), new BigDecimal("3"),
            key("A02", "P4"), new BigDecimal("88"),
            key("A01", "P9"), new BigDecimal("99"));
        return InventorySource.InventoryBatch.fixed(snapshot, flows, categories, costs);
    }

    private static InventorySnapshotRow snapshot(String store, String product, String alias,
                                                 String category, String qty) {
        return new InventorySnapshotRow(store, product, alias, category,
            new BigDecimal(qty), BigDecimal.ZERO);
    }

    private static InventoryFlowRow flow(String date, String store, String product,
                                         String alias, String qtyChange) {
        return new InventoryFlowRow(LocalDate.parse(date), store, product, alias,
            new BigDecimal(qtyChange));
    }

    private static InventoryBackCalculator.ProductKey key(String store, String product) {
        return new InventoryBackCalculator.ProductKey(store, product);
    }

    private static Map<String, Object> retail(String store, String category, String date, int type,
                                              String qty, String list, String actual, String ticket) {
        Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("C_STORE_ID", store);
        row.put("C_CATEGORY_ID", category);
        row.put("BILLDATE", date);
        row.put("TYPE", type);
        row.put("QTY", new BigDecimal(qty));
        row.put("TOT_AMT_LIST", new BigDecimal(list));
        row.put("TOT_AMT_ACTUAL", new BigDecimal(actual));
        row.put("ISACTIVE", "Y");
        row.put("M_RETAIL_ID", ticket);
        return row;
    }

    private static AggregationResult.Group group(AggregationResult result, String category) {
        List<AggregationResult.Group> matches = result.groups().stream()
            .filter(group -> category.equals(group.dimensions().get("category")))
            .toList();
        assertEquals(1, matches.size(), "expected one group for category " + category
            + " but found " + matches.stream().map(AggregationResult.Group::dimensions).toList());
        return matches.get(0);
    }

    private static void assertGroup(AggregationResult result, String category,
                                    String closingQty, String amount, int rows) {
        AggregationResult.Group group = group(result, category);
        assertEquals("A01", group.dimensions().get("store"));
        assertDecimal(closingQty, metric(group, "closing_inventory_qty"));
        assertDecimal(amount, metric(group, "inventory_amount"));
        assertEquals(rows, group.rows());
    }

    private static BigDecimal metric(AggregationResult.Group group, String code) {
        BigDecimal value = group.metrics().get(code);
        assertNotNull(value, "metric " + code + " must be present");
        return value;
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual.toPlainString());
    }

    private static AggregationRequest request(ScopeContext scope, List<MetricDefinition> metrics,
                                              LocalDate from, LocalDate to) {
        ToolContext context = new ToolContext(scope.tenantId(), UUID.randomUUID(),
            Set.of("analyst"), scope, "b2-online-test");
        return new AggregationRequest(context, "V_FA_V_STORAGE1", metrics, from, to);
    }

    private static ErpRowSource fixed(List<Map<String, Object>> rows) {
        return request -> ErpRowSource.RowBatch.fixed(rows);
    }

    private static List<MetricDefinition> inventoryMetrics() {
        return List.of(
            metric("closing_inventory_qty", "期末库存数量", "quantity", 0),
            metric("inventory_amount", "库存金额", "amount", 2));
    }

    private static MetricDefinition metric(String code, String name, String unit, int precision) {
        return new MetricDefinition(UUID.randomUUID(), tenantId(), code, name, List.of(),
            VERSION, VERSION, Map.of(), List.of("store", "category"), List.of(), List.of(),
            unit, precision, unit.equals("amount") ? "CNY" : null, "GB", VERSION,
            LocalDate.of(2026, 12, 1), "已对账", "b2 online");
    }

    private static ScopeContext scope(List<String> stores, List<String> categories) {
        Instant now = Instant.parse("2026-12-16T00:00:00Z");
        return new ScopeContext(tenantId(), UUID.randomUUID(), stores, categories, Map.of(),
            now, now.plusSeconds(3600), "b2-online-kid");
    }

    private static UUID tenantId() {
        return UUID.fromString("11111111-1111-1111-1111-111111111111");
    }
}
