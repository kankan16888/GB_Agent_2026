package com.cdagent.inventory;

import com.cdagent.inventory.InventoryBackCalculator.ProductKey;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 库存指标计算（口径 S2-B2-v1）：
 * - closing_inventory_qty 期末库存数量：反算结果按大类求和，负库存保留；
 * - sell_through_rate 售罄率 = 净零售数量 ÷（净零售数量 + 期末库存数量），
 *   分母为 0 显示 0（§6-3），期末库存为 0 且有销售显示 100%（§6-4），
 *   负库存按公式原样参与分母（§6-6）；
 * - inventory_amount 库存金额：成本价列未定位（BK1），暂不可算，不推算补零。
 */
public final class InventoryMetricCalculator {

    /** 反算键缺少大类信息时的兜底分组，输出中可见，不静默丢弃。 */
    public static final String UNCLASSIFIED = "UNCLASSIFIED";

    private InventoryMetricCalculator() {
    }

    /**
     * 反算结果按大类聚合；无大类信息的键计入 {@link #UNCLASSIFIED}。
     */
    public static Map<String, BigDecimal> closingQtyByCategory(Map<ProductKey, BigDecimal> inventory,
                                                               Map<ProductKey, String> categories) {
        Objects.requireNonNull(inventory, "inventory");
        Objects.requireNonNull(categories, "categories");
        Map<String, BigDecimal> byCategory = new LinkedHashMap<>();
        for (Map.Entry<ProductKey, BigDecimal> entry : inventory.entrySet()) {
            String category = categories.getOrDefault(entry.getKey(), UNCLASSIFIED);
            byCategory.merge(category, entry.getValue(), BigDecimal::add);
        }
        return byCategory;
    }

    /**
     * 售罄率（0~1 区间为常态，负库存按公式原样可为负或大于 1），2 位小数。
     * 分子缺失（null）时返回 null，不推算。
     */
    public static BigDecimal sellThroughRate(BigDecimal netRetailQuantity, BigDecimal closingQty) {
        if (netRetailQuantity == null) {
            return null;
        }
        BigDecimal denominator = netRetailQuantity.add(closingQty);
        if (denominator.signum() == 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        if (closingQty.signum() == 0) {
            return BigDecimal.ONE.setScale(2);
        }
        return netRetailQuantity.divide(denominator, 2, RoundingMode.HALF_UP);
    }
}
