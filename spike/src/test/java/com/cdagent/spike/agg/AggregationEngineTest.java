// spike/src/test/java/com/cdagent/spike/agg/AggregationEngineTest.java
package com.cdagent.spike.agg;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AggregationEngineTest {

    private static SaleRow row(String store, String sku, String status, int qty,
                               String amount, String tag) {
        return new SaleRow(store, sku, "女装", status, qty,
            new BigDecimal(amount), new BigDecimal(tag));
    }

    @Test
    void aggregatesOnlyValidRowsWithHandCalculatedValues() {
        var rows = List.of(
            row("S001", "SKU-A", "已审核", 2, "200.00", "300.00"),
            row("S001", "SKU-B", "已审核", 1, "100.00", "150.00"),
            row("S002", "SKU-A", "已审核", 3, "270.00", "450.00"),
            row("S002", "SKU-C", "已审核", 1, "50.00", "100.00"),
            row("S001", "SKU-A", "已取消", 9, "900.00", "1350.00")
        );
        var inventory = Map.of("SKU-A", 10, "SKU-B", 5, "SKU-C", 5);

        var result = new AggregationEngine().aggregate(rows, inventory);

        assertEquals(7, result.totalQty());
        assertEquals(new BigDecimal("620.00"), result.totalAmount());
        assertEquals(new BigDecimal("1000.00"), result.totalTagAmount());
        assertEquals(new BigDecimal("62.00"), result.discountRate());
        assertEquals(new BigDecimal("25.93"), result.sellThroughRate());
        assertEquals(2, result.byStore().size());
        assertEquals(new BigDecimal("300.00"), result.byStore().get(0).amount());
        assertEquals(new BigDecimal("320.00"), result.byStore().get(1).amount());
    }
}
