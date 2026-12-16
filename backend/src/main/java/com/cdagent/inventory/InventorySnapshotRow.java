package com.cdagent.inventory;

import java.math.BigDecimal;

/**
 * 库存视图（V_FA_V_STORAGE1）规范化行：当前快照，按店铺 + 条码（alias）维度。
 * qty = QTY（数量），amtPriceQty = AMT_PRICEQTY（当前时点系统金额，仅参考；
 * 历史金额因成本价列未定位（BK1）暂不可算，不推算）。
 */
public record InventorySnapshotRow(
    String storeId,
    String productId,
    String aliasId,
    String category,
    BigDecimal qty,
    BigDecimal amtPriceQty) {
}
