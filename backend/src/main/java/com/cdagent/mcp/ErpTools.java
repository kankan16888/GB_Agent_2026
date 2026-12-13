package com.cdagent.mcp;

import com.cdagent.config.AppProperties;
import com.cdagent.dictionary.DictionaryService;
import com.cdagent.dictionary.DimensionResolver;
import com.cdagent.dictionary.FieldDictionary;
import com.cdagent.dictionary.TableDictionary;
import com.cdagent.dictionary.UnknownFieldException;
import com.cdagent.erp.ErpConnectionRepository;
import com.cdagent.erp.SecretCipher;
import com.cdagent.erp.bos.BosConnector;
import com.cdagent.guard.QueryLimits;
import com.cdagent.toolgateway.ToolContext;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 九个只读 ERP 工具的本地实现：表/字段与维度解析走字典，取数走 Bos 连接器。
 * 不做权限、范围、限额与审计裁决（这些由 S2-T4 工具网关统一执行），
 * 但所有表名、字段名与过滤值都在此处做白名单与转义，避免把模型输入拼成原生 SQL。
 */
@Component
public class ErpTools {

    private static final int DEFAULT_PAGE_SIZE = 100;
    private static final int MAX_IDENTIFIER_LENGTH = 64;
    private static final String ID_FIELD = "ID";

    private final ErpConnectionRepository connectionRepository;
    private final SecretCipher secretCipher;
    private final DictionaryService dictionaryService;
    private final DimensionResolver dimensionResolver;
    private final AppProperties properties;
    private final QueryLimits queryLimits;

    public ErpTools(ErpConnectionRepository connectionRepository, SecretCipher secretCipher,
                    DictionaryService dictionaryService, DimensionResolver dimensionResolver,
                    AppProperties properties, QueryLimits queryLimits) {
        this.connectionRepository = connectionRepository;
        this.secretCipher = secretCipher;
        this.dictionaryService = dictionaryService;
        this.dimensionResolver = dimensionResolver;
        this.properties = properties;
        this.queryLimits = queryLimits;
    }

    public Map<String, ToolDefinition.ToolHandler> handlers() {
        Map<String, ToolDefinition.ToolHandler> handlers = new LinkedHashMap<>();
        handlers.put("erp.ping", (args, context) -> ping());
        handlers.put("erp.meta.tables", this::metaTables);
        handlers.put("erp.meta.fields", this::metaFields);
        handlers.put("erp.query", this::query);
        handlers.put("erp.getObject", this::getObject);
        handlers.put("erp.count", this::count);
        handlers.put("erp.resolveStore", this::resolveStore);
        handlers.put("erp.resolveCategory", this::resolveCategory);
        handlers.put("erp.resolveProduct", this::resolveProduct);
        return handlers;
    }

    private Map<String, Object> ping() {
        BosConnector.BosPing ping = connector().ping();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", ping.ok());
        result.put("latency_ms", ping.latencyMs());
        result.put("version", ping.version() == null ? "" : ping.version());
        return result;
    }

    private Map<String, Object> metaTables(Map<String, Object> args, ToolContext context) {
        String keyword = optionalString(args, "keyword");
        List<TableDictionary> tables = dictionaryService.tables(context.tenantId(), keyword);
        List<Map<String, Object>> items = new ArrayList<>();
        for (TableDictionary table : tables) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", table.tableCode());
            item.put("name", table.tableName());
            item.put("subsystem", safe(table.subsystem()));
            item.put("category", safe(table.category()));
            item.put("source_status", safe(table.sourceStatus()));
            items.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tables", items);
        result.put("count", items.size());
        result.put("truncated", items.size() >= DictionaryService.TABLE_LIMIT);
        return result;
    }

    private Map<String, Object> metaFields(Map<String, Object> args, ToolContext context) {
        String table = requireString(args, "table");
        List<FieldDictionary> fields = dictionaryService.fields(context.tenantId(), table);
        List<Map<String, Object>> items = new ArrayList<>();
        for (FieldDictionary field : fields) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", field.fieldCode());
            item.put("section", safe(field.section()));
            item.put("description", safe(field.description()));
            item.put("type", safe(field.dataType()));
            item.put("sensitive", field.sensitive());
            item.put("cost", field.cost());
            items.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("table", table.toUpperCase(Locale.ROOT));
        result.put("fields", items);
        result.put("count", items.size());
        return result;
    }

    private Map<String, Object> query(Map<String, Object> args, ToolContext context) {
        String table = requireString(args, "table");
        List<String> columns = requireColumns(args, "columns");
        validateFields(context.tenantId(), table, columns);

        String condition = buildCondition(context.tenantId(), table, args.get("filters"));
        int pageSize = intArg(args, "page_size", DEFAULT_PAGE_SIZE);
        int offset = intArg(args, "offset", 0);

        BosConnector.BosPageResult page = connector()
            .queryPage(new BosConnector.BosQuery(params(table, columns, condition)), offset, pageSize);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("table", table.toUpperCase(Locale.ROOT));
        result.put("rows", page.rows());
        result.put("total_rows", page.totalRows());
        result.put("page_size", pageSize);
        result.put("offset", offset);
        result.put("has_more", offset + page.rows().size() < page.totalRows());
        result.put("truncated", page.truncated());
        if (page.partial()) {
            result.put("partial", true);
            result.put("partial_reason", page.reason());
        }
        return result;
    }

    private Map<String, Object> getObject(Map<String, Object> args, ToolContext context) {
        String table = requireString(args, "table");
        String id = requireString(args, "id");
        List<String> columns = args.get("columns") == null ? List.of(ID_FIELD) : requireColumns(args, "columns");
        validateFields(context.tenantId(), table, columns);

        String scopeCondition = buildCondition(context.tenantId(), table, args.get("filters"));
        String idCondition = ID_FIELD + " = " + literal("id", id);
        String condition = scopeCondition == null ? idCondition : scopeCondition + " and " + idCondition;
        BosConnector.BosPageResult page = connector()
            .queryPage(new BosConnector.BosQuery(params(table, columns, condition)), 0, 1);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("table", table.toUpperCase(Locale.ROOT));
        result.put("found", !page.rows().isEmpty());
        result.put("row", page.rows().isEmpty() ? null : page.rows().get(0));
        return result;
    }

    private Map<String, Object> count(Map<String, Object> args, ToolContext context) {
        String table = requireString(args, "table");
        dictionaryService.fields(context.tenantId(), table);
        String condition = buildCondition(context.tenantId(), table, args.get("filters"));
        int count = connector().count(new BosConnector.BosQuery(params(table, List.of(ID_FIELD), condition)));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("table", table.toUpperCase(Locale.ROOT));
        result.put("count", count);
        return result;
    }

    private Map<String, Object> resolveStore(Map<String, Object> args, ToolContext context) {
        String keyword = requireString(args, "keyword");
        return resolution(dimensionResolver.resolveStore(context.tenantId(), context.userId(), keyword), null);
    }

    private Map<String, Object> resolveCategory(Map<String, Object> args, ToolContext context) {
        String keyword = requireString(args, "keyword");
        return resolution(dimensionResolver.resolveCategory(context.tenantId(), context.userId(), keyword), null);
    }

    private Map<String, Object> resolveProduct(Map<String, Object> args, ToolContext context) {
        String keyword = requireString(args, "keyword");
        if (keyword.isEmpty()) {
            throw new ToolRegistry.InvalidToolArgumentsException("erp.resolveProduct: keyword must not be blank");
        }
        return resolution(dimensionResolver.resolveProduct(context.tenantId(), keyword), "unavailable");
    }

    private static Map<String, Object> resolution(List<String> matches, String statusOverride) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("matches", matches);
        result.put("count", matches.size());
        result.put("status", statusOverride != null ? statusOverride : (matches.isEmpty() ? "empty" : "ok"));
        return result;
    }

    private BosConnector connector() {
        ErpConnectionRepository.ErpConnectionView view = connectionRepository.find()
            .orElseThrow(() -> new IllegalStateException("ERP 连接未配置"));
        byte[] ciphertext = connectionRepository.findSecretCiphertext()
            .orElseThrow(() -> new IllegalStateException("ERP 凭据缺失"));
        String secret;
        try {
            secret = secretCipher.decrypt(ciphertext);
        } catch (RuntimeException e) {
            throw new IllegalStateException("ERP 凭据无法解密", e);
        }
        return new BosConnector(view.baseUrl(), view.appkey(), secret, view.envelope(), view.pageSize(),
            Duration.ofMillis(view.timeoutMs()), view.rateLimitPerMinute(),
            properties.erp().allowedHosts(), queryLimits);
    }

    private static Map<String, Object> params(String table, List<String> columns, String condition) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("table", table.toUpperCase(Locale.ROOT));
        params.put("columns", columns);
        if (condition != null) {
            params.put("condition", condition);
        }
        return params;
    }

    private void validateFields(UUID tenantId, String table, List<String> requested) {
        Map<String, String> registered = registeredFields(tenantId, table);
        for (String field : requested) {
            requireIdentifier(field);
            if (!registered.containsKey(field.toUpperCase(Locale.ROOT))) {
                throw new UnknownFieldException(table, field);
            }
        }
    }

    private String buildCondition(UUID tenantId, String table, Object filtersValue) {
        if (filtersValue == null) {
            return null;
        }
        if (!(filtersValue instanceof Map<?, ?> filters) || filters.isEmpty()) {
            return null;
        }
        Map<String, String> registered = registeredFields(tenantId, table);
        List<String> clauses = new ArrayList<>();
        for (Map.Entry<?, ?> entry : filters.entrySet()) {
            String field = String.valueOf(entry.getKey());
            requireIdentifier(field);
            String actual = registered.get(field.toUpperCase(Locale.ROOT));
            if (actual == null) {
                throw new UnknownFieldException(table, field);
            }
            Object value = entry.getValue();
            if (value instanceof List<?> values) {
                if (values.isEmpty()) {
                    throw new ToolRegistry.InvalidToolArgumentsException("filter " + field + " must not be empty");
                }
                List<String> rendered = new ArrayList<>();
                for (Object item : values) {
                    rendered.add(literal(field, item));
                }
                clauses.add(actual + " in (" + String.join(", ", rendered) + ")");
            } else {
                clauses.add(actual + " = " + literal(field, value));
            }
        }
        return String.join(" and ", clauses);
    }

    private Map<String, String> registeredFields(UUID tenantId, String table) {
        Map<String, String> byUpper = new LinkedHashMap<>();
        for (FieldDictionary field : dictionaryService.fields(tenantId, table)) {
            byUpper.put(field.fieldCode().toUpperCase(Locale.ROOT), field.fieldCode());
        }
        return byUpper;
    }

    private static String literal(String field, Object value) {
        if (value instanceof String text) {
            return "'" + text.replace("'", "''") + "'";
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString()).toPlainString();
        }
        if (value instanceof Boolean flag) {
            return flag ? "true" : "false";
        }
        throw new ToolRegistry.InvalidToolArgumentsException(
            "filter " + field + " must be a string, number or boolean");
    }

    private static void requireIdentifier(String field) {
        if (field == null || field.isBlank() || field.length() > MAX_IDENTIFIER_LENGTH
            || !field.matches("[A-Za-z0-9_]+")) {
            throw new ToolRegistry.InvalidToolArgumentsException("illegal field identifier: " + field);
        }
    }

    private static String requireString(Map<String, Object> args, String name) {
        Object value = args.get(name);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new ToolRegistry.InvalidToolArgumentsException(
                "argument " + name + " must be a non-blank string");
        }
        return text.trim();
    }

    private static String optionalString(Map<String, Object> args, String name) {
        Object value = args.get(name);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            throw new ToolRegistry.InvalidToolArgumentsException("argument " + name + " must be a string");
        }
        return text.isBlank() ? null : text.trim();
    }

    private static List<String> requireColumns(Map<String, Object> args, String name) {
        Object value = args.get(name);
        if (!(value instanceof List<?> list) || list.isEmpty()) {
            throw new ToolRegistry.InvalidToolArgumentsException(
                "argument " + name + " must be a non-empty array");
        }
        List<String> columns = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw new ToolRegistry.InvalidToolArgumentsException(
                    "argument " + name + " must contain non-blank strings");
            }
            columns.add(text.trim());
        }
        return columns;
    }

    private static int intArg(Map<String, Object> args, String name, int fallback) {
        Object value = args.get(name);
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
