package com.cdagent.mcp;

import com.cdagent.toolgateway.ToolContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 只读工具注册表：tools.json 是唯一清单源，启动时校验名称唯一、Schema 合法且不含写命令。
 * invoke 只做参数 Schema 校验与分派；身份、角色、范围、限额与审计由 S2-T4 工具网关执行。
 */
@Component
public class ToolRegistry {

    static final int EXPECTED_TOOL_COUNT = 9;

    private static final String MANIFEST = "mcp/tools.json";
    private static final List<String> FORBIDDEN_NAME_TOKENS = List.of(
        "create", "modify", "delete", "submit", "unsubmit", "processorder",
        "executesql", "executeaudit", "executewebaction", "executebatch", "import", "sendsms");

    private final Map<String, ToolDefinition> definitions;
    private final Map<String, ToolDefinition.ToolHandler> handlers;

    @Autowired
    public ToolRegistry(ObjectMapper objectMapper, ErpTools erpTools) {
        this(loadManifest(objectMapper), erpTools.handlers());
    }

    ToolRegistry(List<ToolDefinition> loaded, Map<String, ToolDefinition.ToolHandler> handlers) {
        Map<String, ToolDefinition> byName = new LinkedHashMap<>();
        for (ToolDefinition definition : loaded) {
            validateDefinition(definition);
            if (byName.putIfAbsent(definition.name(), definition) != null) {
                throw new IllegalStateException("duplicate tool name: " + definition.name());
            }
        }
        if (byName.size() != EXPECTED_TOOL_COUNT) {
            throw new IllegalStateException("tool manifest must declare " + EXPECTED_TOOL_COUNT
                + " tools, found " + byName.size());
        }
        if (!byName.keySet().equals(handlers.keySet())) {
            throw new IllegalStateException("tool manifest and handlers differ: manifest="
                + byName.keySet() + " handlers=" + handlers.keySet());
        }
        this.definitions = Collections.unmodifiableMap(byName);
        this.handlers = Map.copyOf(handlers);
    }

    public List<ToolDefinition> list() {
        return List.copyOf(definitions.values());
    }

    public Object invoke(String name, Map<String, Object> args, ToolContext context) {
        Map<String, Object> safeArgs = args == null ? Map.of() : args;
        validate(name, safeArgs);
        return execute(name, safeArgs, context);
    }

    /**
     * 供工具网关在第 4 步调用；非法参数必须在取数前失败。
     */
    public void validate(String name, Map<String, Object> args) {
        ToolDefinition definition = definitions.get(name);
        if (definition == null) {
            throw new UnknownToolException(name);
        }
        validateArguments(definition, args == null ? Map.of() : args);
    }

    /**
     * 执行已通过 Schema 校验的参数；调用方必须是工具网关（控制器不直接调用）。
     */
    public Object execute(String name, Map<String, Object> args, ToolContext context) {
        if (!definitions.containsKey(name)) {
            throw new UnknownToolException(name);
        }
        return handlers.get(name).invoke(args == null ? Map.of() : args, context);
    }

    static List<ToolDefinition> loadManifest(ObjectMapper objectMapper) {
        ClassPathResource resource = new ClassPathResource(MANIFEST);
        try (InputStream input = resource.getInputStream()) {
            Manifest manifest = objectMapper.readValue(input, Manifest.class);
            return manifest.tools() == null ? List.of() : manifest.tools();
        } catch (IOException e) {
            throw new IllegalStateException("cannot load mcp tool manifest: " + MANIFEST, e);
        }
    }

    private static void validateDefinition(ToolDefinition definition) {
        if (definition == null || definition.name() == null || definition.name().isBlank()) {
            throw new IllegalStateException("tool definition must declare name");
        }
        String name = definition.name().toLowerCase(Locale.ROOT);
        if (!name.startsWith("erp.")) {
            throw new IllegalStateException("tool must be namespaced under erp.: " + definition.name());
        }
        for (String token : FORBIDDEN_NAME_TOKENS) {
            if (name.contains(token)) {
                throw new IllegalStateException("tool name exposes forbidden command: " + definition.name());
            }
        }
        if (definition.description() == null || definition.description().isBlank()) {
            throw new IllegalStateException("tool must declare description: " + definition.name());
        }
        JsonNode schema = definition.inputSchema();
        if (schema == null || !schema.isObject() || !"object".equals(schema.path("type").asText())) {
            throw new IllegalStateException("tool must declare object input_schema: " + definition.name());
        }
    }

    private static void validateArguments(ToolDefinition definition, Map<String, Object> args) {
        JsonNode schema = definition.inputSchema();
        JsonNode required = schema.path("required");
        for (JsonNode name : required) {
            String field = name.asText();
            if (!args.containsKey(field) || args.get(field) == null) {
                throw invalid(definition, "missing required argument: " + field);
            }
        }

        JsonNode properties = schema.path("properties");
        JsonNode additional = schema.path("additionalProperties");
        if (additional.isBoolean() && !additional.asBoolean()) {
            for (String field : args.keySet()) {
                if (!properties.has(field)) {
                    throw invalid(definition, "unknown argument: " + field);
                }
            }
        }
        properties.fields().forEachRemaining(entry -> {
            Object value = args.get(entry.getKey());
            if (value != null) {
                validateValue(definition, entry.getKey(), entry.getValue(), value);
            }
        });
    }

    private static void validateValue(ToolDefinition definition, String field, JsonNode schema, Object value) {
        String type = schema.path("type").asText("");
        switch (type) {
            case "string" -> {
                if (!(value instanceof String text)) {
                    throw invalid(definition, field + " must be a string");
                }
                int maxLength = schema.path("maxLength").asInt(-1);
                if (maxLength >= 0 && text.length() > maxLength) {
                    throw invalid(definition, field + " exceeds maxLength " + maxLength);
                }
                String pattern = schema.path("pattern").asText("");
                if (!pattern.isEmpty() && !Pattern.compile(pattern).matcher(text).find()) {
                    throw invalid(definition, field + " does not match " + pattern);
                }
            }
            case "integer" -> {
                if (!(value instanceof Integer) && !(value instanceof Long)) {
                    throw invalid(definition, field + " must be an integer");
                }
                long number = ((Number) value).longValue();
                if (schema.has("minimum") && number < schema.path("minimum").asLong()) {
                    throw invalid(definition, field + " must be >= " + schema.path("minimum").asLong());
                }
                if (schema.has("maximum") && number > schema.path("maximum").asLong()) {
                    throw invalid(definition, field + " must be <= " + schema.path("maximum").asLong());
                }
            }
            case "number" -> {
                if (!(value instanceof Number)) {
                    throw invalid(definition, field + " must be a number");
                }
            }
            case "boolean" -> {
                if (!(value instanceof Boolean)) {
                    throw invalid(definition, field + " must be a boolean");
                }
            }
            case "array" -> {
                if (!(value instanceof List<?> list)) {
                    throw invalid(definition, field + " must be an array");
                }
                if (schema.has("minItems") && list.size() < schema.path("minItems").asInt()) {
                    throw invalid(definition, field + " requires at least " + schema.path("minItems").asInt() + " items");
                }
                if (schema.has("maxItems") && list.size() > schema.path("maxItems").asInt()) {
                    throw invalid(definition, field + " allows at most " + schema.path("maxItems").asInt() + " items");
                }
                JsonNode items = schema.path("items");
                for (Object item : list) {
                    if (item == null) {
                        throw invalid(definition, field + " must not contain null");
                    }
                    validateValue(definition, field + "[]", items, item);
                }
            }
            case "object" -> {
                if (!(value instanceof Map<?, ?> map)) {
                    throw invalid(definition, field + " must be an object");
                }
                JsonNode additional = schema.path("additionalProperties");
                if (additional.isBoolean() && !additional.asBoolean()) {
                    throw invalid(definition, field + " does not accept additional properties");
                }
                if (additional.isObject()) {
                    for (Map.Entry<?, ?> entry : map.entrySet()) {
                        if (entry.getValue() == null) {
                            throw invalid(definition, field + "." + entry.getKey() + " must not be null");
                        }
                        validateValue(definition, field + "." + entry.getKey(), additional, entry.getValue());
                    }
                }
            }
            default -> {
                // 未声明 type 的 Schema 不做额外校验
            }
        }
    }

    private static InvalidToolArgumentsException invalid(ToolDefinition definition, String message) {
        return new InvalidToolArgumentsException(definition.name() + ": " + message);
    }

    private record Manifest(List<ToolDefinition> tools) {
    }

    public static class UnknownToolException extends RuntimeException {
        public UnknownToolException(String name) {
            super("unknown tool: " + name);
        }
    }

    public static class InvalidToolArgumentsException extends RuntimeException {
        public InvalidToolArgumentsException(String message) {
            super(message);
        }
    }
}
