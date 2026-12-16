package com.cdagent.inventory;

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
    void aggregateKeyedByStoreAndProduct() {
        // 端到端：快照 + 流水 → 反算 → 大类聚合
        List<InventorySnapshotRow> snapshot = List.of(row("P1", "3101", "10"));
        List<InventoryFlowRow> flows = List.of(new InventoryFlowRow(
            LocalDate.parse("2026-12-01"), STORE, "P1", new BigDecimal("4")));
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
