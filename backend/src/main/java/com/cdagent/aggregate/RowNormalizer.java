package com.cdagent.aggregate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

/**
 * 明细行规范化：只做字段提取、类型转换与异常识别，不推算或补全业务数字。
 * 字段名以真实 V_RETAIL 为准；品类列在真实表中需经商品档案关联，暂由来源提供。
 */
public final class RowNormalizer {

    private static final List<String> STORE_FIELDS = List.of("C_STORE_ID", "STORE_CODE", "STORE_ID", "SHOP_CODE");
    private static final List<String> CATEGORY_FIELDS = List.of(
        "C_CATEGORY_ID", "C_CATE_ID", "C_CLASS_ID", "CATEGORY_CODE", "M_DIM1_ID");
    private static final List<String> DATE_FIELDS = List.of("BILLDATE", "BILL_DATE", "BUSINESS_DATE");
    private static final List<String> TYPE_FIELDS = List.of("TYPE", "BILL_TYPE", "RETAIL_TYPE", "RETAILBILLTYPE");
    private static final List<String> QUANTITY_FIELDS = List.of("QTY", "QUANTITY");
    private static final List<String> LIST_AMOUNT_FIELDS = List.of("TOT_AMT_LIST", "TAG_AMOUNT");
    private static final List<String> ACTUAL_AMOUNT_FIELDS = List.of("TOT_AMT_ACTUAL", "NET_AMOUNT", "AMOUNT");
    private static final List<String> ACTIVE_FIELDS = List.of("ISACTIVE", "IS_ACTIVE", "ACTIVE");
    private static final List<String> TICKET_FIELDS = List.of("M_RETAIL_ID", "RETAIL_ID", "TICKET_ID");

    public Outcome normalize(Map<String, Object> raw) {
        if (raw == null || raw.isEmpty()) {
            return Outcome.rejected("空行");
        }
        String store = text(find(raw, STORE_FIELDS));
        if (store == null) {
            return Outcome.rejected("门店字段缺失");
        }
        String category = text(find(raw, CATEGORY_FIELDS));
        if (category == null) {
            return Outcome.rejected("品类字段缺失");
        }
        LocalDate businessDate = date(find(raw, DATE_FIELDS));
        if (businessDate == null) {
            return Outcome.rejected("业务日期缺失或格式非法");
        }
        Integer type = type(find(raw, TYPE_FIELDS));
        if (type == null) {
            return Outcome.rejected("单据类型缺失或非法");
        }

        boolean retailRow = type == 1 || type == 2;
        BigDecimal quantity = decimal(find(raw, QUANTITY_FIELDS));
        BigDecimal listAmount = decimal(find(raw, LIST_AMOUNT_FIELDS));
        BigDecimal actualAmount = decimal(find(raw, ACTUAL_AMOUNT_FIELDS));

        if (retailRow) {
            if (quantity == null || listAmount == null || actualAmount == null) {
                return Outcome.rejected("数值字段缺失");
            }
            if (type == 1 && (quantity.signum() < 0 || listAmount.signum() < 0 || actualAmount.signum() < 0)) {
                return Outcome.rejected("正常销售行存在负值");
            }
            // 退货行以正数入账、符号由口径决定；数据若已是负数则取绝对值，避免重复扣减。
            quantity = quantity.abs();
            listAmount = listAmount.abs();
            actualAmount = actualAmount.abs();
            if (quantity.signum() == 0) {
                return Outcome.rejected("数量为零");
            }
        } else {
            quantity = quantity == null ? BigDecimal.ZERO : quantity;
            listAmount = listAmount == null ? BigDecimal.ZERO : listAmount;
            actualAmount = actualAmount == null ? BigDecimal.ZERO : actualAmount;
        }

        boolean active = active(find(raw, ACTIVE_FIELDS));
        String ticketId = text(find(raw, TICKET_FIELDS));

        return Outcome.accepted(new NormalizedRow(store, category, businessDate, type, active,
            quantity, actualAmount, listAmount, ticketId));
    }

    /**
     * 规范化后的明细。active 来自 ISACTIVE，type 来自单据类型；是否纳入口径由引擎裁决。
     */
    public record NormalizedRow(
        String store,
        String category,
        LocalDate businessDate,
        int type,
        boolean active,
        BigDecimal quantity,
        BigDecimal actualAmount,
        BigDecimal listAmount,
        String ticketId
    ) {
    }

    /**
     * 单行处理结果：row 为空时 rejection 说明排除原因，计入 invalidRows。
     */
    public record Outcome(NormalizedRow row, String rejection) {

        static Outcome accepted(NormalizedRow row) {
            return new Outcome(row, null);
        }

        static Outcome rejected(String reason) {
            return new Outcome(null, reason);
        }

        public boolean valid() {
            return row != null;
        }
    }

    private static Object find(Map<String, Object> row, List<String> names) {
        for (String name : names) {
            if (row.containsKey(name)) {
                return row.get(name);
            }
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            for (String name : names) {
                if (matches(name, entry.getKey())) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    /**
     * 真实 Bos 的关联字段以 ColumnLink 形式返回（如 {@code M_RETAIL_ID;BILLDATE}），
     * 这里按最后一段物理列名匹配；普通字段仍按完整名匹配。
     */
    private static boolean matches(String name, String key) {
        String trimmed = key.trim();
        if (name.equalsIgnoreCase(trimmed)) {
            return true;
        }
        int separator = trimmed.lastIndexOf(';');
        return separator >= 0 && name.equalsIgnoreCase(trimmed.substring(separator + 1).trim());
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        String text = value.toString().trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer integer(Object value) {
        BigDecimal decimal = decimal(value);
        if (decimal == null) {
            return null;
        }
        try {
            return decimal.intValueExact();
        } catch (ArithmeticException e) {
            return null;
        }
    }

    /**
     * 单据类型：优先数值，其次真实 Bos 返回的中文标签。
     * 1 = 正常零售，2 = 零售退货；其余标签（如赠品）保留为未知类型，由引擎按口径排除。
     */
    private static Integer type(Object value) {
        Integer numeric = integer(value);
        if (numeric != null) {
            return numeric;
        }
        String text = text(value);
        if (text == null) {
            return null;
        }
        return switch (text) {
            case "正常零售", "零售", "销售", "正常销售", "正常销售单" -> 1;
            case "零售退货", "退货", "销售退货" -> 2;
            default -> null;
        };
    }

    private static LocalDate date(Object value) {
        if (value instanceof LocalDate date) {
            return date;
        }
        if (value instanceof java.sql.Date date) {
            return date.toLocalDate();
        }
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        try {
            if (text.matches("\\d{8}")) {
                return LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE);
            }
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static boolean active(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean flag) {
            return flag;
        }
        if (value instanceof Number number) {
            return number.intValue() == 1;
        }
        String text = value.toString().trim();
        return "是".equals(text) || "Y".equalsIgnoreCase(text) || "1".equals(text)
            || "TRUE".equalsIgnoreCase(text);
    }
}
