package com.cdagent.aggregate;

import com.cdagent.metric.MetricDefinition;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;

/**
 * 指标计算：只做确定性汇总，业务数字全部来自明细。
 * S2-T6 先支持 5 个零售侧口径；库存类口径依赖库存快照表，待口径确认后再接入。
 */
public final class MetricCalculator {

    private static final Set<String> SUPPORTED = Set.of(
        "retail_quantity", "retail_amount", "tag_amount", "discount_rate", "avg_ticket");

    private MetricCalculator() {
    }

    /**
     * 分组或合计的累加值，尚未按指标精度舍入。
     */
    public record Totals(
        BigDecimal retailQuantity,
        BigDecimal retailAmount,
        BigDecimal tagAmount,
        long ticketCount
    ) {
        public static Totals zero() {
            return new Totals(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0);
        }
    }

    public static void requireSupported(List<MetricDefinition> metrics) {
        for (MetricDefinition metric : metrics) {
            if (!SUPPORTED.contains(metric.code())) {
                throw new IllegalArgumentException(
                    "指标 " + metric.code() + " 暂不支持本地汇总（库存类口径待库存快照表确认）");
            }
        }
    }

    public static BigDecimal compute(MetricDefinition metric, Totals totals) {
        BigDecimal value = switch (metric.code()) {
            case "retail_quantity" -> totals.retailQuantity();
            case "retail_amount" -> totals.retailAmount();
            case "tag_amount" -> totals.tagAmount();
            case "discount_rate" -> percent(totals.retailAmount(), totals.tagAmount());
            case "avg_ticket" -> tickets(totals.retailAmount(), totals.ticketCount());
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
