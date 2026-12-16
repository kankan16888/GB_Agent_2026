package com.cdagent.inventory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 库存流水反算（口径 S2-B2-v1 §2-3）：历史日 H 末库存 = 当前库存 − Σ(QTYCHANGE where CHANGEDATE > H)。
 *
 * <p>只做确定性加减，不推算、不补全；负库存与零库存按原样保留。
 * 反算键取自当前快照与流水的并集——12 月售罄或新增的商品（当前视图无行）
 * 依靠流水键参与反算，避免历史库存被静默丢弃。</p>
 */
public final class InventoryBackCalculator {

    private InventoryBackCalculator() {
    }

    public record ProductKey(String storeId, String productId) {
    }

    /** 条码（alias）粒度反算键：用于按条码行计算库存金额（逐行保留 2 位小数）。 */
    public record AliasKey(String storeId, String productId, String aliasId) {
    }

    public static Map<ProductKey, BigDecimal> inventoryAt(List<InventorySnapshotRow> snapshot,
                                                          List<InventoryFlowRow> flows,
                                                          LocalDate asOf) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(flows, "flows");
        Objects.requireNonNull(asOf, "asOf");

        Map<ProductKey, BigDecimal> inventory = new LinkedHashMap<>();
        for (InventorySnapshotRow row : snapshot) {
            ProductKey key = new ProductKey(row.storeId(), row.productId());
            inventory.merge(key, row.qty(), BigDecimal::add);
        }
        for (InventoryFlowRow flow : flows) {
            if (!flow.changeDate().isAfter(asOf)) {
                continue;
            }
            ProductKey key = new ProductKey(flow.storeId(), flow.productId());
            inventory.merge(key, flow.qtyChange().negate(), BigDecimal::add);
        }
        return inventory;
    }

    /**
     * 条码（alias）粒度反算：与 {@link #inventoryAt} 同一公式，键细化为店铺 + 商品 + 条码。
     * 客户基准《库存明细》按条码行「数量 × 成本单价」逐行保留 2 位后汇总，
     * 库存金额必须用该粒度计算才能与基准一致（款号粒度会差 0.01 级别舍入）。
     */
    public static Map<AliasKey, BigDecimal> inventoryAtAliasLevel(List<InventorySnapshotRow> snapshot,
                                                                  List<InventoryFlowRow> flows,
                                                                  LocalDate asOf) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(flows, "flows");
        Objects.requireNonNull(asOf, "asOf");

        Map<AliasKey, BigDecimal> inventory = new LinkedHashMap<>();
        for (InventorySnapshotRow row : snapshot) {
            AliasKey key = new AliasKey(row.storeId(), row.productId(), row.aliasId());
            inventory.merge(key, row.qty(), BigDecimal::add);
        }
        for (InventoryFlowRow flow : flows) {
            if (!flow.changeDate().isAfter(asOf)) {
                continue;
            }
            AliasKey key = new AliasKey(flow.storeId(), flow.productId(), flow.aliasId());
            inventory.merge(key, flow.qtyChange().negate(), BigDecimal::add);
        }
        return inventory;
    }
}
