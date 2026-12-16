package com.cdagent.aggregate;

import com.cdagent.inventory.InventoryMetricCalculator;
import com.cdagent.metric.MetricDefinition;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;

/**
 * 指标计算：只做确定性汇总，业务数字全部来自明细与库存反算。
 * 零售侧 5 个口径 + 库存侧 3 个口径（S2-B2-v1：期末库存数量、库存金额、售罄率）。
 * 库存指标值由 {@link AggregationEngine} 按库存来源计算后放入 {@link Totals}，
 * 售罄率复用 {@link InventoryMetricCalculator#sellThroughRate} 的特殊值规则。
 */
public final class MetricCalculator {

    private static final Set<String> RETAIL = Set.of(
        "retail_quantity", "retail_amount", "tag_amount", "discount_rate", "avg_ticket");
    private static final Set<String> INVENTORY = Set.of(
        "closing_inventory_qty", "inventory_amount", "sell_through_rate");
    private static final Set<String> SUPPORTED = Set.of(
        "retail_quantity", "retail_amount", "tag_amount", "discount_rate", "avg_ticket",
        "closing_inventory_qty", "inventory_amount", "sell_through_rate");

    private MetricCalculator() {
    }

    /**
     * 分组或合计的累加值，尚未按指标精度舍入。
     * closingQuantity 为期末库存数量（反算）；closingAmount 为库存金额，
     * 存在成本缺失时为 null（不补零，由引擎输出告警）。
     */
    public record Totals(
        BigDecimal retailQuantity,
        BigDecimal retailAmount,
        BigDecimal tagAmount,
        long ticketCount,
        BigDecimal closingQuantity,
        BigDecimal closingAmount
    ) {
        public static Totals zero() {
            return new Totals(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0,
                BigDecimal.ZERO, BigDecimal.ZERO.setScale(2));
        }
    }

    public static void requireSupported(List<MetricDefinition> metrics) {
        for (MetricDefinition metric : metrics) {
            if (!SUPPORTED.contains(metric.code())) {
                throw new IllegalArgumentException("指标 " + metric.code() + " 暂不支持本地汇总");
            }
        }
    }

    /** 该指标是否需要零售明细作为输入（售罄率分子为净零售数量）。 */
    public static boolean requiresRetail(String code) {
        return RETAIL.contains(code) || "sell_through_rate".equals(code);
    }

    /** 该指标是否需要库存来源（快照 + 流水 + 成本）。 */
    public static boolean requiresInventory(String code) {
        return INVENTORY.contains(code);
    }

    public static BigDecimal compute(MetricDefinition metric, Totals totals) {
        BigDecimal value = switch (metric.code()) {
            case "retail_quantity" -> totals.retailQuantity();
            case "retail_amount" -> totals.retailAmount();
            case "tag_amount" -> totals.tagAmount();
            case "discount_rate" -> percent(totals.retailAmount(), totals.tagAmount());
            case "avg_ticket" -> tickets(totals.retailAmount(), totals.ticketCount());
            case "closing_inventory_qty" -> totals.closingQuantity();
            case "inventory_amount" -> totals.closingAmount();
            case "sell_through_rate" -> InventoryMetricCalculator.sellThroughRate(
                totals.retailQuantity(), totals.closingQuantity());
            default -> throw new IllegalArgumentException("unsupported metric: " + metric.code());
        };
        return value == null ? null : value.setScale(metric.precision(), RoundingMode.HALF_UP);
    }

    private static BigDecimal percent(BigDecimal base, BigDecimal denominator) {
        if (denominator == null || denominator.signum() == 0) {
            return null;
        }
        return base.multiply(BigDecimal.valueOf(100)).divide(denominator, 6, RoundingMode.HALF_UP);
    }

    private static BigDecimal tickets(BigDecimal amount, long ticketCount) {
        if (ticketCount <= 0) {
            return null;
        }
        return amount.divide(BigDecimal.valueOf(ticketCount), 6, RoundingMode.HALF_UP);
    }
}
