package com.cdagent.mcp;

import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * MCP 清单接口：需登录、字段名与设计 6.2 一致、不暴露凭据或写命令。
 */
class McpManifestTest extends AbstractIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper objectMapper;

    @Test
    void manifestRequiresLogin() throws Exception {
        mvc.perform(get("/api/mcp/tools"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void manifestReturnsNineToolsWithSnakeCaseInputSchema() throws Exception {
        JsonNode body = getManifest();

        JsonNode tools = body.path("tools");
        assertEquals(9, tools.size(), "manifest must expose exactly nine read-only tools");
        for (JsonNode tool : tools) {
            assertTrue(tool.hasNonNull("name"), "tool must declare name");
            assertTrue(tool.hasNonNull("description"), "tool must declare description");
            assertTrue(tool.has("input_schema"), "tool must declare input_schema");
            assertFalse(tool.has("inputSchema"), "manifest must not use camelCase inputSchema");
        }

        JsonNode query = find(tools, "erp.query");
        List<String> required = new ArrayList<>();
        query.path("input_schema").path("required").forEach(node -> required.add(node.asText()));
        assertEquals(List.of("table", "columns"), required);
        assertEquals(500,
            query.path("input_schema").path("properties").path("page_size").path("maximum").asInt());
    }

    @Test
    void manifestExposesNoWriteCommandOrCredential() throws Exception {
        Cookie cookie = loginCookie(mvc, "trial-a", "store_a", AuthFixtures.PASSWORD);
        MvcResult result = mvc.perform(get("/api/mcp/tools").cookie(cookie))
            .andExpect(status().isOk())
            .andReturn();
        String raw = result.getResponse().getContentAsString(StandardCharsets.UTF_8).toLowerCase();

        for (String forbidden : List.of("objectcreate", "objectmodify", "objectdelete", "objectsubmit",
            "executeaudit", "executesql", "executewebaction", "sendsms", "executebatch")) {
            assertFalse(raw.contains(forbidden), "manifest must not expose " + forbidden);
        }
        assertFalse(raw.contains("appsecret"), "manifest must not expose appSecret");
        assertFalse(raw.contains("sip_sign"), "manifest must not expose signatures");
    }

    private JsonNode getManifest() throws Exception {
        Cookie cookie = loginCookie(mvc, "trial-a", "store_a", AuthFixtures.PASSWORD);
        MvcResult result = mvc.perform(get("/api/mcp/tools").cookie(cookie))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static JsonNode find(JsonNode tools, String name) {
        for (JsonNode tool : tools) {
            if (name.equals(tool.path("name").asText())) {
                return tool;
            }
        }
        throw new AssertionError("tool not found: " + name);
    }
}
