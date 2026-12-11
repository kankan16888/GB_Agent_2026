package com.cdagent.toolgateway;

import com.cdagent.dictionary.DictionaryService;
import com.cdagent.dictionary.FieldDictionary;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 网关第 8 步：按字典标记做字段级脱敏。
 * 敏感字段一律移除；成本字段只有在“角色授权 + is_cost_authorized”时才保留。
 */
@Component
public class FieldMasker {

    private static final Set<String> ROW_TOOLS = Set.of("erp.query", "erp.getObject");

    private final DictionaryService dictionaryService;

    public FieldMasker(DictionaryService dictionaryService) {
        this.dictionaryService = dictionaryService;
    }

    public Masked mask(ToolContext context, String toolName, Map<String, Object> args, Object data,
                       boolean costAllowed) {
        if (!ROW_TOOLS.contains(toolName) || !(data instanceof Map<?, ?>)) {
            return new Masked(data, List.of());
        }
        if (!(args.get("table") instanceof String table) || table.isBlank()) {
            return new Masked(data, List.of());
        }

        List<FieldDictionary> fields = dictionaryService.fields(context.tenantId(), table);
        Set<String> sensitive = fieldCodes(fields, FieldDictionary::sensitive);
        Set<String> cost = fieldCodes(fields, FieldDictionary::cost);
        if (sensitive.isEmpty() && (cost.isEmpty() || costAllowed)) {
            return new Masked(data, List.of());
        }

        Map<String, Object> copy = new LinkedHashMap<>();
        ((Map<?, ?>) data).forEach((key, value) -> copy.put(String.valueOf(key), value));

        Set<String> removed = new LinkedHashSet<>();
        if (copy.get("rows") instanceof List<?> rows) {
            List<Object> maskedRows = new ArrayList<>();
            for (Object row : rows) {
                maskedRows.add(maskRow(row, sensitive, cost, costAllowed, removed));
            }
            copy.put("rows", maskedRows);
        }
        if (copy.get("row") instanceof Map<?, ?>) {
            copy.put("row", maskRow(copy.get("row"), sensitive, cost, costAllowed, removed));
        }
        if (!removed.isEmpty()) {
            copy.put("masked_fields", List.copyOf(removed));
        }
        return new Masked(copy, List.copyOf(removed));
    }

    private static Object maskRow(Object row, Set<String> sensitive, Set<String> cost, boolean costAllowed,
                                  Set<String> removed) {
        if (!(row instanceof Map<?, ?> map)) {
            return row;
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        map.forEach((key, value) -> copy.put(String.valueOf(key), value));
        for (String key : new ArrayList<>(copy.keySet())) {
            String upper = key.toUpperCase(Locale.ROOT);
            if (sensitive.contains(upper) || (!costAllowed && cost.contains(upper))) {
                copy.remove(key);
                removed.add(key);
            }
        }
        return copy;
    }

    private static Set<String> fieldCodes(List<FieldDictionary> fields,
                                          java.util.function.Predicate<FieldDictionary> predicate) {
        return fields.stream()
            .filter(predicate)
            .map(FieldDictionary::fieldCode)
            .map(code -> code.toUpperCase(Locale.ROOT))
            .collect(Collectors.toSet());
    }

    public record Masked(Object data, List<String> fields) {
    }
}
