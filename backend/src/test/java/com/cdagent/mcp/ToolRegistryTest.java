package com.cdagent.mcp;

import com.cdagent.toolgateway.ToolContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 只读工具注册表：清单契约、参数校验与分派。不访问数据库与网络。
 */
class ToolRegistryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final ToolContext CONTEXT = new ToolContext(
        UUID.fromString("11111111-1111-1111-1111-111111111111"),
        UUID.fromString("a7000000-0000-0000-0000-000000000001"),
        Set.of("store_manager"), null, "trace-t3");

    private static final List<String> EXPECTED_TOOLS = List.of(
        "erp.ping",
        "erp.meta.tables",
        "erp.meta.fields",
        "erp.query",
        "erp.getObject",
        "erp.count",
        "erp.resolveStore",
        "erp.resolveCategory",
        "erp.resolveProduct");

    @Test
    void manifestDeclaresExactlyNineReadOnlyTools() {
        ToolRegistry registry = registry();

        List<String> names = registry.list().stream().map(ToolDefinition::name).toList();

        assertEquals(9, names.size());
        assertEquals(new LinkedHashSet<>(EXPECTED_TOOLS), new LinkedHashSet<>(names));
    }

    @Test
    void everyToolPublishesNameDescriptionAndInputSchema() {
        for (ToolDefinition definition : registry().list()) {
            assertFalse(definition.name().isBlank(), "tool name must not be blank");
            assertFalse(definition.description().isBlank(), definition.name() + " must have description");
            assertTrue(definition.inputSchema().isObject(), definition.name() + " must publish input_schema");
            assertEquals("object", definition.inputSchema().path("type").asText(),
                definition.name() + " input_schema must be an object schema");
        }
    }

    @Test
    void querySchemaRequiresTableAndColumns() {
        JsonNode schema = schemaOf("erp.query");

        List<String> required = new ArrayList<>();
        schema.path("required").forEach(node -> required.add(node.asText()));

        assertEquals(List.of("table", "columns"), required);
        assertEquals(1, schema.path("properties").path("columns").path("minItems").asInt());
    }

    @Test
    void queryPageSizeCapsAtFiveHundred() {
        JsonNode pageSize = schemaOf("erp.query").path("properties").path("page_size");

        assertEquals("integer", pageSize.path("type").asText());
        assertEquals(1, pageSize.path("minimum").asInt());
        assertEquals(500, pageSize.path("maximum").asInt());
    }

    @Test
    void manifestContainsNoWriteOrNativeSqlTools() {
        List<String> forbidden = List.of(
            "create", "modify", "delete", "submit", "unsubmit", "processorder",
            "executesql", "executeaudit", "executewebaction", "executebatch", "import", "sendsms");

        for (ToolDefinition definition : registry().list()) {
            String name = definition.name().toLowerCase(Locale.ROOT);
            assertTrue(name.startsWith("erp."), "tool must be namespaced under erp.: " + name);
            for (String token : forbidden) {
                assertFalse(name.contains(token), name + " must not expose write command token " + token);
            }
        }
    }

    @Test
    void unknownToolIsRejected() {
        ToolRegistry.UnknownToolException error = assertThrows(ToolRegistry.UnknownToolException.class,
            () -> registry().invoke("erp.ObjectCreate", Map.of(), CONTEXT));

        assertTrue(error.getMessage().contains("erp.ObjectCreate"));
    }

    @Test
    void missingRequiredArgumentIsRejectedBeforeDispatch() {
        assertThrows(ToolRegistry.InvalidToolArgumentsException.class,
            () -> registry().invoke("erp.query", Map.of("table", "C_ORDER"), CONTEXT));
    }

    @Test
    void unknownArgumentIsRejectedToBlockTenantOrScopeOverrides() {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("table", "C_ORDER");
        args.put("columns", List.of("ID"));
        args.put("tenantId", "22222222-2222-2222-2222-222222222222");

        assertThrows(ToolRegistry.InvalidToolArgumentsException.class,
            () -> registry().invoke("erp.query", args, CONTEXT));
    }

    @Test
    void pageSizeAboveMaximumIsRejected() {
        Map<String, Object> args = Map.of(
            "table", "C_ORDER",
            "columns", List.of("ID"),
            "page_size", 501);

        assertThrows(ToolRegistry.InvalidToolArgumentsException.class,
            () -> registry().invoke("erp.query", args, CONTEXT));
    }

    @Test
    void dispatchesValidatedArgumentsToHandler() {
        Object result = registry().invoke("erp.ping", Map.of(), CONTEXT);

        assertEquals("called:erp.ping", result);
    }

    @Test
    void registryRejectsDuplicateToolNames() {
        List<ToolDefinition> definitions = new ArrayList<>(validDefinitions());
        definitions.add(definitions.get(0));

        assertThrows(IllegalStateException.class, () -> new ToolRegistry(definitions, handlers()));
    }

    @Test
    void registryRejectsWriteCommandsInManifest() {
        List<ToolDefinition> definitions = validDefinitions();
        definitions.set(0, new ToolDefinition("erp.ObjectCreate", "写命令", objectSchema()));

        assertThrows(IllegalStateException.class, () -> new ToolRegistry(definitions, handlers()));
    }

    @Test
    void registryRejectsToolWithoutHandler() {
        List<ToolDefinition> definitions = validDefinitions();
        Map<String, ToolDefinition.ToolHandler> handlers = new LinkedHashMap<>(handlers());
        handlers.remove("erp.ping");

        assertThrows(IllegalStateException.class, () -> new ToolRegistry(definitions, handlers));
    }

    @Test
    void registryRejectsManifestThatIsNotObjectSchema() {
        List<ToolDefinition> definitions = validDefinitions();
        ObjectNode schema = MAPPER.createObjectNode().put("type", "array");
        definitions.set(0, new ToolDefinition("erp.ping", "错误 schema", schema));

        assertThrows(IllegalStateException.class, () -> new ToolRegistry(definitions, handlers()));
    }

    private static ToolRegistry registry() {
        return new ToolRegistry(validDefinitions(), handlers());
    }

    private static List<ToolDefinition> validDefinitions() {
        return new ArrayList<>(ToolRegistry.loadManifest(MAPPER));
    }

    private static Map<String, ToolDefinition.ToolHandler> handlers() {
        Map<String, ToolDefinition.ToolHandler> handlers = new LinkedHashMap<>();
        for (String name : EXPECTED_TOOLS) {
            handlers.put(name, (args, context) -> "called:" + name);
        }
        return handlers;
    }

    private static JsonNode schemaOf(String tool) {
        return registry().list().stream()
            .filter(definition -> definition.name().equals(tool))
            .findFirst()
            .orElseThrow()
            .inputSchema();
    }

    private static ObjectNode objectSchema() {
        ObjectNode schema = MAPPER.createObjectNode();
        schema.put("type", "object");
        schema.putObject("properties");
        return schema;
    }
}
