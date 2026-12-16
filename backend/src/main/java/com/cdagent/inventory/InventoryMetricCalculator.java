package com.cdagent.inventory;

import com.cdagent.inventory.InventoryBackCalculator.ProductKey;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 库存指标计算（口径 S2-B2-v1）：
 * - closing_inventory_qty 期末库存数量：反算结果按大类求和，负库存保留；
 * - sell_through_rate 售罄率 = 净零售数量 ÷（净零售数量 + 期末库存数量），
 *   分母为 0 显示 0（§6-3），期末库存为 0 且有销售显示 100%（§6-4），
 *   负库存按公式原样参与分母（§6-6）；
 * - inventory_amount 库存金额：数量 × 成本单价（§5-1 修改项；成本单价来自《经销商商品成本》
 *   PERCOST，缺失时按 Q4 由调用方用款号 PRECOST 兜底），按大类聚合、金额 2 位小数；
 *   成本缺失的键不补零，单独返回。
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
     * 库存金额按大类聚合结果：amountByCategory 为 2 位小数金额；missingCosts 为缺成本单价的反算键（不补零）。
     */
    public record AmountResult<K>(Map<String, BigDecimal> amountByCategory, List<K> missingCosts) {
    }

    /**
     * 库存金额：金额 = 数量 × 成本单价（负库存保留负金额，§5-4），逐行金额保留 2 位小数后再按大类求和
     * （与客户基准《库存明细》逐条码行金额口径一致，键应为条码 alias 粒度）。
     * 数量为 0 的键不产生输出；成本单价缺失的键返回在 missingCosts 中，不推算、不补零。
     */
    public static <K> AmountResult<K> closingAmountByCategory(Map<K, BigDecimal> inventory,
                                                              Map<K, BigDecimal> unitCosts,
                                                              Map<K, String> categories) {
        Objects.requireNonNull(inventory, "inventory");
        Objects.requireNonNull(unitCosts, "unitCosts");
        Objects.requireNonNull(categories, "categories");
        Map<String, BigDecimal> byCategory = new LinkedHashMap<>();
        List<K> missingCosts = new ArrayList<>();
        for (Map.Entry<K, BigDecimal> entry : inventory.entrySet()) {
            BigDecimal quantity = entry.getValue();
            if (quantity == null || quantity.signum() == 0) {
                continue;
            }
            BigDecimal unitCost = unitCosts.get(entry.getKey());
            if (unitCost == null) {
                missingCosts.add(entry.getKey());
                continue;
            }
            String category = categories.getOrDefault(entry.getKey(), UNCLASSIFIED);
            BigDecimal lineAmount = quantity.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
            byCategory.merge(category, lineAmount, BigDecimal::add);
        }
        return new AmountResult<>(byCategory, List.copyOf(missingCosts));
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
