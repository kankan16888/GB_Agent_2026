package com.cdagent.toolgateway;

import com.cdagent.dictionary.DictionaryService;
import com.cdagent.dictionary.FieldDictionary;
import com.cdagent.mcp.ToolRegistry;
import com.cdagent.scope.ScopeContext;
import com.cdagent.scope.ScopeGuard;
import com.cdagent.scope.ScopeViolationException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 网关第 5 步：把会话范围注入为服务端过滤条件，调用方无法覆盖。
 *
 * 范围 = 门店 × 品类，任一维度为空即无数据，不调用 Bos。
 * 数据表必须能同时表达门店与品类两个维度，否则拒绝（不允许静默缩小后继续）。
 * 明细表（如 M_RETAILITEM）没有门店/品类物理列时，使用已实测的 ColumnLink：
 * {@code M_RETAIL_ID;C_STORE_ID} 与 {@code M_PRODUCT_ID;M_DIM1_ID}。
 */
@Component
public class ScopeInjector {

    private static final Set<String> DATA_TOOLS = Set.of("erp.query", "erp.count", "erp.getObject");
    private static final List<String> STORE_COLUMNS = List.of(
        "C_STORE_ID", "STORE_CODE", "STOREID", "C_STORE", "SHOP_CODE", "SHOP_ID",
        "M_RETAIL_ID;C_STORE_ID");
    private static final List<String> CATEGORY_COLUMNS = List.of(
        "C_CATEGORY_ID", "C_CATE_ID", "C_CLASS_ID", "CATEGORY_CODE", "C_CATEGORY", "CATE_ID",
        "M_PRODUCT_ID;M_DIM1_ID");

    private final DictionaryService dictionaryService;
    private final ScopeGuard scopeGuard;

    public ScopeInjector(DictionaryService dictionaryService, ScopeGuard scopeGuard) {
        this.dictionaryService = dictionaryService;
        this.scopeGuard = scopeGuard;
    }

    public Decision inject(ToolContext context, String toolName, Map<String, Object> args) {
        if (!DATA_TOOLS.contains(toolName)) {
            return Decision.of(args, false);
        }
        ScopeContext scope = context.scope();
        if (scope == null) {
            throw new ScopeViolationException();
        }
        if (scope.stores().isEmpty() || scope.categories().isEmpty()) {
            return Decision.of(args, true);
        }
        if (!(args.get("table") instanceof String table) || table.isBlank()) {
            throw new ScopeViolationException();
        }

        Map<String, String> fields = registeredFields(context.tenantId(), table);
        String storeColumn = findColumn(fields, STORE_COLUMNS);
        String categoryColumn = findColumn(fields, CATEGORY_COLUMNS);
        if (storeColumn == null || categoryColumn == null) {
            throw new ScopeNotEnforceableException(toolName, table);
        }

        Map<String, Object> filters = new LinkedHashMap<>();
        if (args.get("filters") instanceof Map<?, ?> caller) {
            caller.forEach((key, value) -> filters.put(String.valueOf(key), value));
        }

        enforceCallerFilter(filters, storeColumn, scope, true);
        enforceCallerFilter(filters, categoryColumn, scope, false);
        if (!present(filters, storeColumn)) {
            filters.put(storeColumn, narrow(scope.stores()));
        }
        if (!present(filters, categoryColumn)) {
            filters.put(categoryColumn, narrow(scope.categories()));
        }

        Map<String, Object> scoped = new LinkedHashMap<>(args);
        scoped.put("filters", filters);
        return Decision.of(scoped, false);
    }

    private void enforceCallerFilter(Map<String, Object> filters, String column, ScopeContext scope,
                                     boolean storeDimension) {
        Object value = value(filters, column);
        if (value == null) {
            return;
        }
        List<String> requested = values(column, value);
        if (storeDimension) {
            scopeGuard.requireWithin(scope, requested, List.of());
        } else {
            scopeGuard.requireWithin(scope, List.of(), requested);
        }
    }

    private Map<String, String> registeredFields(java.util.UUID tenantId, String table) {
        Map<String, String> byUpper = new LinkedHashMap<>();
        for (FieldDictionary field : dictionaryService.fields(tenantId, table)) {
            byUpper.put(field.fieldCode().toUpperCase(Locale.ROOT), field.fieldCode());
        }
        return byUpper;
    }

    private static String findColumn(Map<String, String> fields, List<String> candidates) {
        for (String candidate : candidates) {
            int separator = candidate.indexOf(';');
            String head = separator >= 0 ? candidate.substring(0, separator) : candidate;
            if (fields.containsKey(head.toUpperCase(Locale.ROOT))) {
                return separator >= 0 ? candidate : fields.get(head.toUpperCase(Locale.ROOT));
            }
        }
        return null;
    }

    private static Object value(Map<String, Object> filters, String column) {
        for (Map.Entry<String, Object> entry : filters.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(column)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static boolean present(Map<String, Object> filters, String column) {
        return filters.keySet().stream().anyMatch(key -> key.equalsIgnoreCase(column));
    }

    private static List<String> values(String column, Object raw) {
        if (raw instanceof String text) {
            return List.of(text);
        }
        if (raw instanceof List<?> list) {
            List<String> values = new ArrayList<>();
            for (Object item : list) {
                if (!(item instanceof String text)) {
                    throw new ToolRegistry.InvalidToolArgumentsException(
                        "filter " + column + " must be a string or string array");
                }
                values.add(text);
            }
            return values;
        }
        throw new ToolRegistry.InvalidToolArgumentsException(
            "filter " + column + " must be a string or string array");
    }

    private static Object narrow(List<String> allowed) {
        return allowed.size() == 1 ? allowed.get(0) : List.copyOf(allowed);
    }

    public record Decision(Map<String, Object> args, boolean noData) {
        static Decision of(Map<String, Object> args, boolean noData) {
            return new Decision(args, noData);
        }
    }

    public static class ScopeNotEnforceableException extends RuntimeException {
        public ScopeNotEnforceableException(String toolName, String table) {
            super("scope cannot be enforced for " + toolName + " on table " + table);
        }
    }
}
