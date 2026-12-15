package com.cdagent.erp.bos;

import com.cdagent.dictionary.UnknownFieldException;
import com.cdagent.mcp.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bos Query Expression 构造契约：叶子、and/or 组合与值转义。
 */
class BosQueryExpressionTest {

    private static final Map<String, String> FIELDS = Map.of(
        "C_STORE_ID", "C_STORE_ID",
        "C_CATEGORY_ID", "C_CATEGORY_ID");

    @Test
    void buildsLeafWithEqualsCondition() {
        Map<String, Object> expression = BosQueryExpression.build(
            Map.of("C_STORE_ID", "318"), "M_RETAIL", FIELDS);

        assertEquals(Map.of("column", "C_STORE_ID", "condition", "=318"), expression);
    }

    @Test
    void combinesMultipleFieldsWithAnd() {
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("C_STORE_ID", "318");
        filters.put("C_CATEGORY_ID", "C01");

        Map<String, Object> expression = BosQueryExpression.build(filters, "M_RETAIL", FIELDS);

        assertEquals("and", expression.get("combine"));
        assertEquals(Map.of("column", "C_STORE_ID", "condition", "=318"), expression.get("expr1"));
        assertEquals(Map.of("column", "C_CATEGORY_ID", "condition", "=C01"), expression.get("expr2"));
    }

    @Test
    void combinesListValuesWithOr() {
        Map<String, Object> expression = BosQueryExpression.build(
            Map.of("C_STORE_ID", List.of("318", "319")), "M_RETAIL", FIELDS);

        assertEquals("or", expression.get("combine"));
        assertEquals(Map.of("column", "C_STORE_ID", "condition", "=318"), expression.get("expr1"));
        assertEquals(Map.of("column", "C_STORE_ID", "condition", "=319"), expression.get("expr2"));
    }

    @Test
    void returnsNullWhenNoFilters() {
        assertNull(BosQueryExpression.build(null, "M_RETAIL", FIELDS));
        assertNull(BosQueryExpression.build(Map.of(), "M_RETAIL", FIELDS));
    }

    @Test
    void rejectsUnregisteredField() {
        assertThrows(UnknownFieldException.class, () -> BosQueryExpression.build(
            Map.of("NOT_A_FIELD", "x"), "M_RETAIL", FIELDS));
    }

    @Test
    void rejectsConditionInjectionCharacters() {
        ToolRegistry.InvalidToolArgumentsException error = assertThrows(
            ToolRegistry.InvalidToolArgumentsException.class,
            () -> BosQueryExpression.build(Map.of("C_STORE_ID", "318 or 1=1"), "M_RETAIL", FIELDS));
        assertTrue(error.getMessage().contains("illegal characters"));
    }

    @Test
    void rejectsEmptyArrayFilter() {
        assertThrows(ToolRegistry.InvalidToolArgumentsException.class,
            () -> BosQueryExpression.build(Map.of("C_STORE_ID", List.of()), "M_RETAIL", FIELDS));
    }

    @Test
    void andTreatsNullAsIdentity() {
        Map<String, Object> leaf = BosQueryExpression.leaf("ID", "42");
        assertEquals(leaf, BosQueryExpression.and(null, leaf));
        assertEquals(leaf, BosQueryExpression.and(leaf, null));
    }

    @Test
    void acceptsColumnLinkWhenHeadIsRegistered() {
        Map<String, String> fields = Map.of("M_RETAIL_ID", "M_RETAIL_ID",
            "M_PRODUCT_ID", "M_PRODUCT_ID");

        Map<String, Object> expression = BosQueryExpression.build(
            Map.of("M_RETAIL_ID;C_STORE_ID", "318"), "M_RETAILITEM", fields);

        assertEquals(Map.of("column", "M_RETAIL_ID;C_STORE_ID", "condition", "=318"), expression);
    }

    @Test
    void rejectsColumnLinkWithUnregisteredHead() {
        Map<String, String> fields = Map.of("M_RETAIL_ID", "M_RETAIL_ID");

        assertThrows(UnknownFieldException.class, () -> BosQueryExpression.build(
            Map.of("M_PRODUCT_ID;M_DIM1_ID", "3098"), "M_RETAILITEM", fields));
    }

    @Test
    void keepsDateRangeConditionWithoutEqualsPrefix() {
        Map<String, String> fields = Map.of("M_RETAIL_ID", "M_RETAIL_ID");

        Map<String, Object> expression = BosQueryExpression.build(
            Map.of("M_RETAIL_ID;BILLDATE", "20261201~20261204"), "M_RETAILITEM", fields);

        assertEquals(Map.of("column", "M_RETAIL_ID;BILLDATE", "condition", "20261201~20261204"),
            expression);
    }

    @Test
    void rejectsMalformedDateRange() {
        Map<String, String> fields = Map.of("M_RETAIL_ID", "M_RETAIL_ID");

        assertThrows(ToolRegistry.InvalidToolArgumentsException.class, () -> BosQueryExpression.build(
            Map.of("M_RETAIL_ID;BILLDATE", "20261201~x"), "M_RETAILITEM", fields));
    }
}
