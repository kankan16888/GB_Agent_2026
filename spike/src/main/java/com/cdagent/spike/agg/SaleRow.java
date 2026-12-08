// spike/src/main/java/com/cdagent/spike/agg/SaleRow.java
package com.cdagent.spike.agg;

import java.math.BigDecimal;

public record SaleRow(
    String storeId,
    String sku,
    String category,
    String status,
    int qty,
    BigDecimal amount,
    BigDecimal tagAmount
) {}
