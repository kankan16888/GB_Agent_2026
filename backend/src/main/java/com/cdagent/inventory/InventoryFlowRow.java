package com.cdagent.inventory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 库存流水（FA_STORAGE_FTP）规范化行：店铺 + 条码（alias）维度的变动数量。
 * changeDate 一律取 CHANGEDATE（变动日期）——owner 修正（2026-12-16）：
 * 反算按 CHANGEDATE，不得用单据日期 BILLDATE。
 */
public record InventoryFlowRow(
    LocalDate changeDate,
    String storeId,
    String productId,
    String aliasId,
    BigDecimal qtyChange) {

    /**
     * Bos 日期值可能是 yyyy-MM-dd、yyyyMMdd 或带时间的 ISO 字符串，取日期部分。
     */
    public static LocalDate parseDate(Object value) {
        String text = String.valueOf(value).trim();
        if (text.length() > 10) {
            text = text.substring(0, 10);
        }
        if (text.matches("\\d{8}")) {
            return LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE);
        }
        return LocalDate.parse(text);
    }
}
