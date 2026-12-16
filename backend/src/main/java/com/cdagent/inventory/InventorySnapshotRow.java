package com.cdagent.inventory;

import java.math.BigDecimal;

/**
 * 库存视图（V_FA_V_STORAGE1）规范化行：当前快照，按店铺 + 条码（alias）维度。
 * qty = QTY（数量）；amtPriceQty = AMT_PRICEQTY（当前时点系统金额，仅参考，不作为历史金额口径——
 * 历史金额按《经销商商品成本》PERCOST × 反算数量逐条码行计算，见 InventoryMetricCalculator）。
 */
public record InventorySnapshotRow(
    String storeId,
    String productId,
    String aliasId,
    String category,
    BigDecimal qty,
    BigDecimal amtPriceQty) {
}
