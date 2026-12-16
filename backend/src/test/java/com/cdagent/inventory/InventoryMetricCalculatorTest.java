package com.cdagent.inventory;

import com.cdagent.inventory.InventoryBackCalculator.AliasKey;
import com.cdagent.inventory.InventoryBackCalculator.ProductKey;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 库存指标单测（固定假数据）：期末库存数量按大类聚合、售罄率特殊值规则（口径 S2-B2-v1 §6）。
 */
class InventoryMetricCalculatorTest {

    private static final String STORE = "347";

    private static InventorySnapshotRow row(String product, String category, String qty) {
        return new InventorySnapshotRow(STORE, product, product + "-A", category,
            new BigDecimal(qty), BigDecimal.ZERO);
    }

    @Test
    void closingQtyGroupsByCategoryAndKeepsNegatives() {
        List<InventorySnapshotRow> snapshot = List.of(
            row("P1", "3101", "100"),
            row("P2", "3101", "-3"),
            row("P3", "3166", "50"));
        Map<InventoryBackCalculator.ProductKey, BigDecimal> inventory =
            Map.of(
                new InventoryBackCalculator.ProductKey(STORE, "P1"), new BigDecimal("100"),
                new InventoryBackCalculator.ProductKey(STORE, "P2"), new BigDecimal("-3"),
                new InventoryBackCalculator.ProductKey(STORE, "P3"), new BigDecimal("50"));
        Map<InventoryBackCalculator.ProductKey, String> categories = Map.of(
            new InventoryBackCalculator.ProductKey(STORE, "P1"), "3101",
            new InventoryBackCalculator.ProductKey(STORE, "P2"), "3101",
            new InventoryBackCalculator.ProductKey(STORE, "P3"), "3166");

        Map<String, BigDecimal> byCategory =
            InventoryMetricCalculator.closingQtyByCategory(inventory, categories);

        assertEquals(new BigDecimal("97"), byCategory.get("3101"));
        assertEquals(new BigDecimal("50"), byCategory.get("3166"));
        assertEquals(new BigDecimal("147"),
            byCategory.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    @Test
    void productsMissingCategoryGoToUnclassifiedBucket() {
        // 反算键只存在于流水（12 月售罄商品），无大类信息 → 计入"未分类"，不静默丢弃
        Map<InventoryBackCalculator.ProductKey, BigDecimal> inventory = Map.of(
            new InventoryBackCalculator.ProductKey(STORE, "P9"), new BigDecimal("7"));
        Map<InventoryBackCalculator.ProductKey, String> categories = Map.of();

        Map<String, BigDecimal> byCategory =
            InventoryMetricCalculator.closingQtyByCategory(inventory, categories);

        assertEquals(new BigDecimal("7"), byCategory.get("UNCLASSIFIED"));
    }

    @Test
    void sellThroughRoundsToTwoDecimals() {
        // 基准自洽数据：469 / (469 + 1896) = 0.19831 → 0.20
        BigDecimal rate = InventoryMetricCalculator.sellThroughRate(
            new BigDecimal("469"), new BigDecimal("1896"));
        assertEquals(new BigDecimal("0.20"), rate);
    }

    @Test
    void sellThroughFullSelloutShowsOne() {
        // 期末库存为 0 且有销售 → 100%（§6-4）
        assertEquals(new BigDecimal("1.00"),
            InventoryMetricCalculator.sellThroughRate(new BigDecimal("5"), BigDecimal.ZERO));
    }

    @Test
    void sellThroughZeroDenominatorShowsZero() {
        // 分母为 0 → 0（§6-3）
        assertEquals(new BigDecimal("0.00"),
            InventoryMetricCalculator.sellThroughRate(BigDecimal.ZERO, BigDecimal.ZERO));
    }

    @Test
    void sellThroughNegativeClosingParticipatesByFormula() {
        // 负库存参与分母（§6-6）：2 / (2 - 3) = -2.00
        assertEquals(new BigDecimal("-2.00"),
            InventoryMetricCalculator.sellThroughRate(new BigDecimal("2"), new BigDecimal("-3")));
    }

    @Test
    void nullNetRetailYieldsNullRate() {
        // 无零售数据（分子缺失）时返回 null，不推算补零
        assertNull(InventoryMetricCalculator.sellThroughRate(null, new BigDecimal("10")));
    }

    @Test
    void closingAmountMultipliesQtyByUnitCostPerCategory() {
        ProductKey p1 = new ProductKey(STORE, "P1");
        ProductKey p2 = new ProductKey(STORE, "P2");
        ProductKey p3 = new ProductKey(STORE, "P3");
        Map<ProductKey, BigDecimal> inventory = Map.of(
            p1, new BigDecimal("100"),
            p2, new BigDecimal("-3"),
            p3, new BigDecimal("50"));
        Map<ProductKey, BigDecimal> unitCosts = Map.of(
            p1, new BigDecimal("12.5"),
            p2, new BigDecimal("12.5"),
            p3, new BigDecimal("20.005"));
        Map<ProductKey, String> categories = Map.of(p1, "3101", p2, "3101", p3, "3166");

        InventoryMetricCalculator.AmountResult<ProductKey> result =
            InventoryMetricCalculator.closingAmountByCategory(inventory, unitCosts, categories);

        // 负库存保留负金额（§5-4）：100×12.5 + (-3)×12.5 = 1212.50；50×20.005 = 1000.25
        assertEquals(new BigDecimal("1212.50"), result.amountByCategory().get("3101"));
        assertEquals(new BigDecimal("1000.25"), result.amountByCategory().get("3166"));
        assertTrue(result.missingCosts().isEmpty());
    }

    @Test
    void closingAmountRoundsEachBarcodeLineBeforeSumming() {
        // 客户基准口径：逐条码行金额保留 2 位后再按大类汇总（与按款号汇总后舍入可差 0.01）
        AliasKey a1 = new AliasKey(STORE, "P1", "P1-A");
        AliasKey a2 = new AliasKey(STORE, "P1", "P1-B");
        Map<AliasKey, BigDecimal> inventory = Map.of(
            a1, BigDecimal.ONE, a2, BigDecimal.ONE);
        Map<AliasKey, BigDecimal> unitCosts = Map.of(
            a1, new BigDecimal("1.005"), a2, new BigDecimal("1.005"));
        Map<AliasKey, String> categories = Map.of(a1, "3101", a2, "3101");

        InventoryMetricCalculator.AmountResult<AliasKey> result =
            InventoryMetricCalculator.closingAmountByCategory(inventory, unitCosts, categories);

        // 逐行 1.005 → 1.01，合计 2.02；若先汇总再舍入会得到 2.01
        assertEquals(new BigDecimal("2.02"), result.amountByCategory().get("3101"));
    }

    @Test
    void missingCostIsReportedNotZeroed() {
        ProductKey p1 = new ProductKey(STORE, "P1");
        ProductKey p2 = new ProductKey(STORE, "P2");
        Map<ProductKey, BigDecimal> inventory = Map.of(
            p1, new BigDecimal("10"), p2, new BigDecimal("5"));
        Map<ProductKey, BigDecimal> unitCosts = Map.of(p1, new BigDecimal("8"));
        Map<ProductKey, String> categories = Map.of(p1, "3101", p2, "3166");

        InventoryMetricCalculator.AmountResult<ProductKey> result =
            InventoryMetricCalculator.closingAmountByCategory(inventory, unitCosts, categories);

        assertEquals(new BigDecimal("80.00"), result.amountByCategory().get("3101"));
        assertNull(result.amountByCategory().get("3166"));
        assertEquals(List.of(p2), result.missingCosts());
    }

    @Test
    void zeroQuantityKeysDoNotRequireCost() {
        ProductKey p1 = new ProductKey(STORE, "P1");
        InventoryMetricCalculator.AmountResult<ProductKey> result =
            InventoryMetricCalculator.closingAmountByCategory(
                Map.of(p1, BigDecimal.ZERO), Map.of(), Map.of(p1, "3101"));

        assertTrue(result.amountByCategory().isEmpty());
        assertTrue(result.missingCosts().isEmpty());
    }

    @Test
    void aggregateKeyedByStoreAndProduct() {
        // 端到端：快照 + 流水 → 反算 → 大类聚合
        List<InventorySnapshotRow> snapshot = List.of(row("P1", "3101", "10"));
        List<InventoryFlowRow> flows = List.of(new InventoryFlowRow(
            LocalDate.parse("2026-12-01"), STORE, "P1", "P1-A", new BigDecimal("4")));
        Map<InventoryBackCalculator.ProductKey, BigDecimal> inventory =
            InventoryBackCalculator.inventoryAt(snapshot, flows, LocalDate.of(2026, 11, 30));

        Map<InventoryBackCalculator.ProductKey, String> categories = new HashMap<>();
        categories.put(new InventoryBackCalculator.ProductKey(STORE, "P1"), "3101");

        Map<String, BigDecimal> byCategory =
            InventoryMetricCalculator.closingQtyByCategory(inventory, categories);
        assertEquals(new BigDecimal("6"), byCategory.get("3101"));
        assertTrue(byCategory instanceof LinkedHashMap);
    }
}
