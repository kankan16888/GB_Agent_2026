// spike/src/main/java/com/cdagent/spike/agg/AggregationEngine.java
package com.cdagent.spike.agg;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AggregationEngine {

    public record StoreTotal(String storeId, int qty, BigDecimal amount, BigDecimal tagAmount) {}

    public record AggregationResult(
        int totalQty,
        BigDecimal totalAmount,
        BigDecimal totalTagAmount,
        BigDecimal discountRate,
        BigDecimal sellThroughRate,
        List<StoreTotal> byStore
    ) {}

    public AggregationResult aggregate(List<SaleRow> rows, Map<String, Integer> inventoryBySku) {
        int qty = 0;
        BigDecimal amount = BigDecimal.ZERO;
        BigDecimal tag = BigDecimal.ZERO;
        Map<String, int[]> storeQty = new LinkedHashMap<>();
        Map<String, BigDecimal[]> storeAmount = new LinkedHashMap<>();

        for (SaleRow row : rows) {
            if (!"已审核".equals(row.status())) {
                continue;
            }
            qty += row.qty();
            amount = amount.add(row.amount());
            tag = tag.add(row.tagAmount());

            storeQty.computeIfAbsent(row.storeId(), k -> new int[1])[0] += row.qty();
            var bucket = storeAmount.computeIfAbsent(row.storeId(),
                k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            bucket[0] = bucket[0].add(row.amount());
            bucket[1] = bucket[1].add(row.tagAmount());
        }

        int inventoryTotal = inventoryBySku.values().stream().mapToInt(Integer::intValue).sum();
        BigDecimal discount = tag.signum() == 0 ? BigDecimal.ZERO
            : amount.multiply(BigDecimal.valueOf(100)).divide(tag, 2, RoundingMode.HALF_UP);
        int denominator = qty + inventoryTotal;
        BigDecimal sellThrough = denominator == 0 ? BigDecimal.ZERO
            : BigDecimal.valueOf(qty).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);

        List<StoreTotal> byStore = new ArrayList<>();
        storeQty.forEach((store, q) -> {
            var a = storeAmount.get(store);
            byStore.add(new StoreTotal(store, q[0], a[0].setScale(2, RoundingMode.HALF_UP),
                a[1].setScale(2, RoundingMode.HALF_UP)));
        });

        return new AggregationResult(qty, amount.setScale(2, RoundingMode.HALF_UP),
            tag.setScale(2, RoundingMode.HALF_UP), discount, sellThrough, byStore);
    }
}
