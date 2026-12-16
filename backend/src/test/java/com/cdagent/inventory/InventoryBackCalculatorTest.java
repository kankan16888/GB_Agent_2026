package com.cdagent.inventory;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 库存流水反算单测（固定假数据）：历史日 H 末库存 = 当前库存 − Σ(QTYCHANGE where CHANGEDATE > H)。
 * 日期一律按 CHANGEDATE（变动日期），不得用单据日期。
 */
class InventoryBackCalculatorTest {

    private static final LocalDate AS_OF = LocalDate.of(2026, 11, 30);
    private static final String STORE = "347";

    private static InventorySnapshotRow snapshot(String product, String qty) {
        return new InventorySnapshotRow(STORE, product, product + "-A", "3101",
            new BigDecimal(qty), BigDecimal.ZERO);
    }

    private static InventoryFlowRow flow(String product, String date, String change) {
        return new InventoryFlowRow(LocalDate.parse(date), STORE, product, product + "-A",
            new BigDecimal(change));
    }

    private static InventoryFlowRow flow(String product, String alias, String date, String change) {
        return new InventoryFlowRow(LocalDate.parse(date), STORE, product, alias,
            new BigDecimal(change));
    }

    @Test
    void subtractsChangesStrictlyAfterAsOfDate() {
        // 当前 10；12-01 入库 +4、12-02 销售 -3 → 11-30 = 10 - (4 - 3) = 9
        List<InventorySnapshotRow> snapshot = List.of(snapshot("P1", "10"));
        List<InventoryFlowRow> flows = List.of(
            flow("P1", "2026-12-01", "4"),
            flow("P1", "2026-12-02", "-3"));

        Map<InventoryBackCalculator.ProductKey, BigDecimal> result =
            InventoryBackCalculator.inventoryAt(snapshot, flows, AS_OF);

        assertEquals(new BigDecimal("9"),
            result.get(new InventoryBackCalculator.ProductKey(STORE, "P1")));
    }

    @Test
    void changeOnAsOfDateItselfIsPartOfAsOfEndOfDay() {
        // 11-30 当天的变动属于 11-30 营业结果，不参与反算扣减
        List<InventorySnapshotRow> snapshot = List.of(snapshot("P1", "10"));
        List<InventoryFlowRow> flows = List.of(
            flow("P1", "2026-11-30", "5"),
            flow("P1", "2026-12-01", "2"));

        Map<InventoryBackCalculator.ProductKey, BigDecimal> result =
            InventoryBackCalculator.inventoryAt(snapshot, flows, AS_OF);

        assertEquals(new BigDecimal("8"),
            result.get(new InventoryBackCalculator.ProductKey(STORE, "P1")));
    }

    @Test
    void productOnlyInFlowsStillGetsBackCalculated() {
        // 12-05 入库 +6、12-10 全部售出 -6 → 当前无库存行；11-30 库存应为 0（键仍存在）
        List<InventorySnapshotRow> snapshot = List.of();
        List<InventoryFlowRow> flows = List.of(
            flow("P9", "2026-12-05", "6"),
            flow("P9", "2026-12-10", "-6"));

        Map<InventoryBackCalculator.ProductKey, BigDecimal> result =
            InventoryBackCalculator.inventoryAt(snapshot, flows, AS_OF);

        assertEquals(new BigDecimal("0"),
            result.get(new InventoryBackCalculator.ProductKey(STORE, "P9")));
    }

    @Test
    void productSoldOutAfterAsOfIsRecoveredFromFlows() {
        // 11-30 有 5 件，12 月全部售出 → 当前视图无该商品行，但流水键给出 5
        List<InventorySnapshotRow> snapshot = List.of();
        List<InventoryFlowRow> flows = List.of(flow("P2", "2026-12-08", "-5"));

        Map<InventoryBackCalculator.ProductKey, BigDecimal> result =
            InventoryBackCalculator.inventoryAt(snapshot, flows, AS_OF);

        assertEquals(new BigDecimal("5"),
            result.get(new InventoryBackCalculator.ProductKey(STORE, "P2")));
    }

    @Test
    void negativeCurrentQtyAndChangesAreKeptAsIs() {
        // 当前 -2；12 月盘点损益 +3 → 11-30 = -2 - 3 = -5（负库存保留）
        List<InventorySnapshotRow> snapshot = List.of(snapshot("P3", "-2"));
        List<InventoryFlowRow> flows = List.of(flow("P3", "2026-12-03", "3"));

        Map<InventoryBackCalculator.ProductKey, BigDecimal> result =
            InventoryBackCalculator.inventoryAt(snapshot, flows, AS_OF);

        assertEquals(new BigDecimal("-5"),
            result.get(new InventoryBackCalculator.ProductKey(STORE, "P3")));
    }

    @Test
    void keysAreSeparatedByStore() {
        InventorySnapshotRow otherStore = new InventorySnapshotRow("318", "P1", "P1-A", "3101",
            new BigDecimal("100"), BigDecimal.ZERO);
        InventoryFlowRow otherStoreFlow = new InventoryFlowRow(LocalDate.parse("2026-12-01"),
            "318", "P1", "P1-A", new BigDecimal("10"));

        Map<InventoryBackCalculator.ProductKey, BigDecimal> result =
            InventoryBackCalculator.inventoryAt(
                List.of(snapshot("P1", "10"), otherStore),
                List.of(flow("P1", "2026-12-01", "2"), otherStoreFlow), AS_OF);

        assertEquals(new BigDecimal("8"),
            result.get(new InventoryBackCalculator.ProductKey(STORE, "P1")));
        assertEquals(new BigDecimal("90"),
            result.get(new InventoryBackCalculator.ProductKey("318", "P1")));
    }

    @Test
    void aliasLevelBackCalculationKeepsBarcodeRowsSeparate() {
        // 同款两个条码 alias：A 当前 3（12-01 卖出 1），B 当前 4 → 11-30 A=4、B=4
        List<InventorySnapshotRow> snapshot = List.of(
            new InventorySnapshotRow(STORE, "P1", "P1-A", "3101", new BigDecimal("3"), BigDecimal.ZERO),
            new InventorySnapshotRow(STORE, "P1", "P1-B", "3101", new BigDecimal("4"), BigDecimal.ZERO));
        List<InventoryFlowRow> flows = List.of(flow("P1", "P1-A", "2026-12-01", "-1"));

        Map<InventoryBackCalculator.AliasKey, BigDecimal> result =
            InventoryBackCalculator.inventoryAtAliasLevel(snapshot, flows, AS_OF);

        assertEquals(new BigDecimal("4"),
            result.get(new InventoryBackCalculator.AliasKey(STORE, "P1", "P1-A")));
        assertEquals(new BigDecimal("4"),
            result.get(new InventoryBackCalculator.AliasKey(STORE, "P1", "P1-B")));
    }

    @Test
    void multipleSnapshotRowsForSameProductAreAggregated() {
        // 同款多颜色尺码（多 alias）多行：当前视图按行相加，不丢行
        List<InventorySnapshotRow> snapshot = List.of(
            snapshot("P1", "3"),
            snapshot("P1", "4"));
        List<InventoryFlowRow> flows = List.of();

        Map<InventoryBackCalculator.ProductKey, BigDecimal> result =
            InventoryBackCalculator.inventoryAt(snapshot, flows, AS_OF);

        assertEquals(new BigDecimal("7"),
            result.get(new InventoryBackCalculator.ProductKey(STORE, "P1")));
        assertTrue(result.size() == 1);
    }
}
