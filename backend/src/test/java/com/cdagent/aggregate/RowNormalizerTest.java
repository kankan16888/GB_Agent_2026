package com.cdagent.aggregate;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 Bos 明细行规范化：ColumnLink 路径、中文单据类型与 是/否 有效位。
 */
class RowNormalizerTest {

    private final RowNormalizer normalizer = new RowNormalizer();

    @Test
    void normalizesRealRetailItemColumnLinks() {
        RowNormalizer.Outcome outcome = normalizer.normalize(realRow("正常零售", "是"));

        assertTrue(outcome.valid(), () -> "rejected: " + outcome.rejection());
        RowNormalizer.NormalizedRow row = outcome.row();
        assertEquals("318", row.store());
        assertEquals("3098", row.category());
        assertEquals("2026-12-01", row.businessDate().toString());
        assertEquals(1, row.type());
        assertTrue(row.active());
        assertDecimal("2", row.quantity());
        assertDecimal("160", row.actualAmount());
        assertDecimal("200", row.listAmount());
        assertEquals("R001", row.ticketId());
    }

    @Test
    void mapsReturnLabelToTypeTwo() {
        RowNormalizer.Outcome outcome = normalizer.normalize(realRow("零售退货", "是"));

        assertTrue(outcome.valid());
        assertEquals(2, outcome.row().type());
    }

    @Test
    void rejectsUnknownDocumentTypeLabel() {
        RowNormalizer.Outcome outcome = normalizer.normalize(realRow("赠品", "是"));

        assertFalse(outcome.valid());
        assertEquals("单据类型缺失或非法", outcome.rejection());
    }

    @Test
    void treatsChineseNoAsInactiveWithoutRejectingRow() {
        RowNormalizer.Outcome outcome = normalizer.normalize(realRow("正常零售", "否"));

        assertTrue(outcome.valid());
        assertFalse(outcome.row().active());
    }

    @Test
    void keepsNumericTypeAndActiveFlagForFixtures() {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("C_STORE_ID", "A01");
        raw.put("C_CATEGORY_ID", "C01");
        raw.put("BILLDATE", "20261201");
        raw.put("TYPE", 1);
        raw.put("QTY", 1);
        raw.put("TOT_AMT_LIST", 10);
        raw.put("TOT_AMT_ACTUAL", 9);
        raw.put("ISACTIVE", "Y");
        raw.put("M_RETAIL_ID", "R001");

        RowNormalizer.Outcome outcome = normalizer.normalize(raw);

        assertTrue(outcome.valid());
        assertEquals(1, outcome.row().type());
        assertTrue(outcome.row().active());
    }

    private static Map<String, Object> realRow(String typeLabel, String activeLabel) {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("M_RETAIL_ID;C_STORE_ID", "318");
        raw.put("M_PRODUCT_ID;M_DIM1_ID", "3098");
        raw.put("M_RETAIL_ID;BILLDATE", "20261201");
        raw.put("M_RETAIL_ID;RETAILBILLTYPE", typeLabel);
        raw.put("QTY", 2);
        raw.put("TOT_AMT_LIST", 200);
        raw.put("TOT_AMT_ACTUAL", 160);
        raw.put("ISACTIVE", activeLabel);
        raw.put("M_RETAIL_ID", "R001");
        return raw;
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
