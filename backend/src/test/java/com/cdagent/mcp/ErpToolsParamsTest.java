package com.cdagent.mcp;

import com.cdagent.erp.bos.BosEnvelope;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 工具层发给 Bos 的 Query 参数必须把过滤表达式放在 {@code params} 键下，
 * 不能在顶层放 {@code condition} 字符串——真实 Bos 会忽略后者。
 */
class ErpToolsParamsTest {

    @Test
    void nestsExpressionUnderParamsKey() {
        Map<String, Object> expression = Map.of("column", "C_STORE_ID", "condition", "=318");

        Map<String, Object> params = ErpTools.params("m_retail", List.of("ID"), expression);

        assertEquals("M_RETAIL", params.get("table"));
        assertEquals(expression, params.get("params"));
        assertEquals(false, params.containsKey("condition"));
    }

    @Test
    void omitsParamsWhenNoFilter() {
        Map<String, Object> params = ErpTools.params("M_RETAIL", List.of("ID"), null);

        assertEquals(false, params.containsKey("params"));
        assertEquals(false, params.containsKey("condition"));
    }

    @Test
    void serializedTransactionKeepsNestedExpression() {
        Map<String, Object> expression = Map.of("column", "C_STORE_ID", "condition", "=318");
        Map<String, Object> params = ErpTools.params("M_RETAIL", List.of("ID"), expression);

        Map<String, Object> transaction = BosEnvelope.v08("Query", params).get(0);

        assertEquals("Query", transaction.get("command"));
        @SuppressWarnings("unchecked")
        Map<String, Object> nested = (Map<String, Object>) transaction.get("params");
        assertEquals(expression, nested.get("params"));
    }
}
