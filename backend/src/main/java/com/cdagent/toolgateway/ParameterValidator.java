package com.cdagent.toolgateway;

import com.cdagent.dictionary.DictionaryService;
import com.cdagent.dictionary.FieldDictionary;
import com.cdagent.dictionary.UnknownFieldException;
import com.cdagent.mcp.ToolRegistry;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 网关第 4 步：Schema 校验之后，再按当前字典版本校验表、列与过滤字段。
 * 未登记字段在这里失败，不会转发 Bos。
 */
@Component
public class ParameterValidator {

    private final ToolRegistry toolRegistry;
    private final DictionaryService dictionaryService;

    public ParameterValidator(ToolRegistry toolRegistry, DictionaryService dictionaryService) {
        this.toolRegistry = toolRegistry;
        this.dictionaryService = dictionaryService;
    }

    public void validate(ToolContext context, String toolName, Map<String, Object> args) {
        toolRegistry.validate(toolName, args);

        if (!(args.get("table") instanceof String table)) {
            return;
        }
        Set<String> registered = dictionaryService.fields(context.tenantId(), table).stream()
            .map(FieldDictionary::fieldCode)
            .map(code -> code.toUpperCase(Locale.ROOT))
            .collect(Collectors.toSet());
        validateColumns(args.get("columns"), registered, table);
        validateFilters(args.get("filters"), registered, table);
    }

    private static void validateColumns(Object value, Set<String> registered, String table) {
        if (value == null) {
            return;
        }
        if (!(value instanceof List<?> columns)) {
            throw new ToolRegistry.InvalidToolArgumentsException("columns must be an array");
        }
        for (Object column : columns) {
            requireRegistered(String.valueOf(column), registered, table);
        }
    }

    private static void validateFilters(Object value, Set<String> registered, String table) {
        if (value == null) {
            return;
        }
        if (!(value instanceof Map<?, ?> filters)) {
            throw new ToolRegistry.InvalidToolArgumentsException("filters must be an object");
        }
        for (Object field : filters.keySet()) {
            requireRegistered(String.valueOf(field), registered, table);
        }
    }

    private static void requireRegistered(String field, Set<String> registered, String table) {
        if (!field.matches("[A-Za-z0-9_]+(?:;[A-Za-z0-9_]+)*")) {
            throw new ToolRegistry.InvalidToolArgumentsException("illegal field identifier: " + field);
        }
        // ColumnLink 只校验首段；后续段由 Bos 关联表解析。
        String head = field.contains(";") ? field.substring(0, field.indexOf(';')) : field;
        if (!registered.contains(head.toUpperCase(Locale.ROOT))) {
            throw new UnknownFieldException(table, field);
        }
    }
}
