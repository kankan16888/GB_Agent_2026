package com.cdagent.toolgateway;

import com.cdagent.dictionary.DictionaryService;
import com.cdagent.dictionary.FieldDictionary;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 字段脱敏：敏感字段一律移除；成本字段只有“角色授权 + is_cost_authorized”才可见。
 */
class FieldMaskerTest {

    private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID USER = UUID.fromString("a7000000-0000-0000-0000-000000000003");
    private static final String TABLE = "T_SALES";

    private final DictionaryService dictionaryService = mock(DictionaryService.class);
    private final FieldMasker masker = new FieldMasker(dictionaryService);
    private final ToolContext context = new ToolContext(TENANT, USER, Set.of("store_manager"), null, "trace-t4");

    @Test
    void removesCostFieldsWhenUserIsNotCostAuthorized() {
        givenFields();

        FieldMasker.Masked masked = masker.mask(context, "erp.query", Map.of("table", TABLE), data(), false);
        Map<?, ?> row = firstRow(masked);

        assertFalse(row.containsKey("COSTPRICE"));
        assertTrue(row.containsKey("AMOUNT"));
        assertTrue(masked.fields().contains("COSTPRICE"));
    }

    @Test
    void keepsCostFieldsWhenAuthorized() {
        givenFields();

        FieldMasker.Masked masked = masker.mask(context, "erp.query", Map.of("table", TABLE), data(), true);
        Map<?, ?> row = firstRow(masked);

        assertTrue(row.containsKey("COSTPRICE"));
        assertFalse(masked.fields().contains("COSTPRICE"));
    }

    @Test
    void alwaysRemovesSensitiveFieldsEvenWhenCostAuthorized() {
        givenFields();

        FieldMasker.Masked masked = masker.mask(context, "erp.query", Map.of("table", TABLE), data(), true);
        Map<?, ?> row = firstRow(masked);

        assertFalse(row.containsKey("PASSWORD"));
        assertTrue(masked.fields().contains("PASSWORD"));
    }

    @Test
    void leavesNonRowToolsUntouched() {
        Map<String, Object> ping = Map.of("ok", true, "latency_ms", 5);

        FieldMasker.Masked masked = masker.mask(context, "erp.ping", Map.of(), ping, false);

        assertEquals(ping, masked.data());
        assertTrue(masked.fields().isEmpty());
    }

    private void givenFields() {
        when(dictionaryService.fields(TENANT, TABLE)).thenReturn(List.of(
            field("ID", false, false),
            field("AMOUNT", false, false),
            field("COSTPRICE", false, true),
            field("PASSWORD", true, false)));
    }

    private static FieldDictionary field(String code, boolean sensitive, boolean cost) {
        return new FieldDictionary(UUID.randomUUID(), TENANT, UUID.randomUUID(), UUID.randomUUID(),
            "检索用字段", code, "", "", "", "", "", sensitive, cost);
    }

    private static Map<String, Object> data() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("ID", "1");
        row.put("AMOUNT", 100);
        row.put("COSTPRICE", 60);
        row.put("PASSWORD", "secret");
        return Map.of("rows", List.of(row));
    }

    private static Map<?, ?> firstRow(FieldMasker.Masked masked) {
        Map<?, ?> body = (Map<?, ?>) masked.data();
        return (Map<?, ?>) ((List<?>) body.get("rows")).get(0);
    }
}
