// spike/src/test/java/com/cdagent/spike/agg/AggregationBenchmarkTest.java
package com.cdagent.spike.agg;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AggregationBenchmarkTest {

    @Test
    void aggregates200kRowsWithin30Seconds() {
        int count = 200_000;
        long expectedQty = 0;
        List<SaleRow> rows = new ArrayList<>(count);
        Map<String, Integer> inventory = new HashMap<>();
        for (int i = 0; i < count; i++) {
            int sku = i % 1000;
            int qty = (i % 3) + 1;
            expectedQty += qty;
            rows.add(new SaleRow(
                "S" + (i % 200), "SKU-" + sku, "品类-" + (sku % 20), "已审核",
                qty, new BigDecimal("100.00"), new BigDecimal("150.00")));
            inventory.put("SKU-" + sku, 50);
        }

        var engine = new AggregationEngine();
        long begin = System.nanoTime();
        var result = assertTimeoutPreemptively(Duration.ofSeconds(30),
            () -> engine.aggregate(rows, inventory));
        long ms = (System.nanoTime() - begin) / 1_000_000;

        assertEquals(expectedQty, result.totalQty());
        System.out.printf("G2 benchmark: rows=%d, elapsedMs=%d, totalAmount=%s%n",
            count, ms, result.totalAmount());
    }
}
