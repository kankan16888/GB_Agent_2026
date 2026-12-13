package com.cdagent.toolgateway;

import com.cdagent.db.PostgresTestSupport;
import com.cdagent.dictionary.DictionaryBundle;
import com.cdagent.dictionary.DictionaryService;
import com.cdagent.guard.PartialResult;
import com.cdagent.guard.QueryLimits;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 工具网关：五类拒绝、范围短路、审计与端点唯一性。测试不访问真实 Bos。
 */
@Import(ToolGatewayTest.LimitConfig.class)
class ToolGatewayTest extends AbstractIntegrationTest {

    static final String TABLE = "T_SALES";
    static final AtomicBoolean LIMIT_EXCEEDED = new AtomicBoolean(false);

    @Autowired
    MockMvc mvc;

    @Autowired
    DictionaryService dictionaryService;

    @Autowired
    RequestMappingHandlerMapping handlerMapping;

    @Autowired
    ScopeInjector scopeInjector;

    @Autowired
    com.cdagent.scope.ScopeService scopeService;

    @BeforeEach
    void importDictionary() {
        dictionaryService.importVersion(AuthFixtures.TENANT_A,
            new DictionaryBundle("t4-" + UUID.randomUUID(), "test", List.of(
                new DictionaryBundle.TableEntry(90001, TABLE, "测试销售", "test", "test", "", "ok", "",
                    List.of(
                        new DictionaryBundle.FieldEntry("检索用字段", "ID", "主键", "数字", "", "", "", false, false),
                        new DictionaryBundle.FieldEntry("检索用字段", "C_STORE_ID", "店仓", "字符串", "", "", "", false, false),
                        new DictionaryBundle.FieldEntry("检索用字段", "C_CATEGORY_ID", "品类", "字符串", "", "", "", false, false),
                        new DictionaryBundle.FieldEntry("检索用字段", "AMOUNT", "成交金额", "数字", "", "", "", false, false),
                        new DictionaryBundle.FieldEntry("检索用字段", "COSTPRICE", "成本价", "数字", "", "", "", false, true),
                        new DictionaryBundle.FieldEntry("检索用字段", "PASSWORD", "密码", "字符串", "", "", "", true, false))),
                new DictionaryBundle.TableEntry(90002, "T_STORE_ONLY", "仅门店表", "test", "test", "", "ok", "",
                    List.of(
                        new DictionaryBundle.FieldEntry("检索用字段", "C_STORE_ID", "店仓", "字符串", "", "", "", false, false),
                        new DictionaryBundle.FieldEntry("检索用字段", "AMOUNT", "金额", "数字", "", "", "", false, false))))));
    }

    @Test
    void injectsServerScopeFiltersIntoDataToolArguments() {
        ToolContext context = new ToolContext(AuthFixtures.TENANT_A, AuthFixtures.SPECIALIST_A,
            java.util.Set.of("merchandise_specialist"),
            scopeService.resolve(AuthFixtures.TENANT_A, AuthFixtures.SPECIALIST_A), "trace-t4");

        ScopeInjector.Decision decision = scopeInjector.inject(context, "erp.query",
            new java.util.LinkedHashMap<>(Map.of("table", TABLE, "columns", List.of("AMOUNT"))));

        Map<?, ?> filters = (Map<?, ?>) decision.args().get("filters");
        assertFalse(decision.noData());
        assertEquals("S001", filters.get("C_STORE_ID"));
        assertEquals("C110", filters.get("C_CATEGORY_ID"));
    }

    @Test
    void tableWithoutCategoryColumnIsRejectedInsteadOfLeakingBroaderData() {
        ToolContext context = new ToolContext(AuthFixtures.TENANT_A, AuthFixtures.SPECIALIST_A,
            java.util.Set.of("merchandise_specialist"),
            scopeService.resolve(AuthFixtures.TENANT_A, AuthFixtures.SPECIALIST_A), "trace-t4");

        assertThrows(ScopeInjector.ScopeNotEnforceableException.class, () -> scopeInjector.inject(
            context, "erp.query", new java.util.LinkedHashMap<>(Map.of(
                "table", "T_STORE_ONLY", "columns", List.of("AMOUNT")))));
    }

    @AfterEach
    void resetLimit() {
        LIMIT_EXCEEDED.set(false);
    }

    @Test
    void toolEndpointRequiresLogin() throws Exception {
        mvc.perform(post("/api/tools/erp.query").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("{}")))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void emptyCategoryScopeReturnsEmptyWithoutCallingErp() throws Exception {
        mvc.perform(post("/api/tools/erp.query").with(csrf())
                .cookie(loginCookie(mvc, "trial-a", "store_a", AuthFixtures.PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("{\"table\":\"T_SALES\",\"columns\":[\"AMOUNT\"]}"))
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("empty_scope"))
            .andExpect(jsonPath("$.rows").value(0));
    }

    @Test
    void outOfScopeStoreFilterIsForbiddenAndAudited() throws Exception {
        long before = auditCount("security.scope_violation");

        mvc.perform(post("/api/tools/erp.query").with(csrf())
                .cookie(loginCookie(mvc, "trial-a", "specialist_a", AuthFixtures.PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("{\"table\":\"T_SALES\",\"columns\":[\"AMOUNT\"],"
                    + "\"filters\":{\"C_STORE_ID\":\"S101\"}}"))
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error").value("scope_violation"));

        assertTrue(auditCount("security.scope_violation") > before,
            "scope violation must be audited");
    }

    @Test
    void unregisteredFieldIsRejectedBeforeErpCall() throws Exception {
        mvc.perform(post("/api/tools/erp.query").with(csrf())
                .cookie(loginCookie(mvc, "trial-a", "specialist_a", AuthFixtures.PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("{\"table\":\"T_SALES\",\"columns\":[\"NOT_A_FIELD\"]}"))
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("invalid_arguments"));
    }

    @Test
    void unknownToolReturnsNotFound() throws Exception {
        mvc.perform(post("/api/tools/erp.ObjectCreate").with(csrf())
                .cookie(loginCookie(mvc, "trial-a", "specialist_a", AuthFixtures.PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("{}"))
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error").value("unknown_tool"));
    }

    @Test
    void userWithoutRoleIsForbidden() throws Exception {
        mvc.perform(post("/api/tools/erp.ping").with(csrf())
                .cookie(loginCookie(mvc, "trial-a", "noscope_a", AuthFixtures.PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("{}"))
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isForbidden());
    }

    @Test
    void exceededLimitReturnsTooManyRequests() throws Exception {
        LIMIT_EXCEEDED.set(true);

        mvc.perform(post("/api/tools/erp.query").with(csrf())
                .cookie(loginCookie(mvc, "trial-a", "specialist_a", AuthFixtures.PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("{\"table\":\"T_SALES\",\"columns\":[\"AMOUNT\"],"
                    + "\"filters\":{\"C_STORE_ID\":\"S001\"}}"))
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.error").value("rate_limited"));
    }

    @Test
    void auditRecordsToolCallWithoutArgumentValues() throws Exception {
        mvc.perform(post("/api/tools/erp.query").with(csrf())
                .cookie(loginCookie(mvc, "trial-a", "store_a", AuthFixtures.PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("{\"table\":\"T_SALES\",\"columns\":[\"AMOUNT\"]}"))
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk());

        String detail = JdbcClient.create(PostgresTestSupport.adminDataSource())
            .sql("select detail::text from audit.audit_events where action = 'tool.call' "
                + "order by audit_id desc limit 1")
            .query(String.class)
            .single();

        assertTrue(detail.contains("tool_call_id"), "audit must record tool_call_id");
        assertTrue(detail.contains("trace_id"), "audit must record trace_id");
        assertTrue(detail.contains("duration_ms"), "audit must record duration_ms");
        assertTrue(detail.contains("T_SALES"), "audit should record table name");
        assertFalse(detail.contains("S001"), "audit must not record argument values");
    }

    @Test
    void onlyToolControllerExposesToolEndpoints() {
        List<String> toolPatterns = handlerMapping.getHandlerMethods().keySet().stream()
            .flatMap(info -> info.getPatternValues().stream())
            .filter(pattern -> pattern.startsWith("/api/tools"))
            .toList();

        assertEquals(List.of("/api/tools/{tool}"), toolPatterns);
    }

    private static String body(String json) {
        return json;
    }

    private static long auditCount(String action) {
        return JdbcClient.create(PostgresTestSupport.adminDataSource())
            .sql("select count(*) from audit.audit_events where action = :action")
            .param("action", action)
            .query(Long.class)
            .single();
    }

    @TestConfiguration
    static class LimitConfig {

        @Bean
        @org.springframework.context.annotation.Primary
        QueryLimits testQueryLimits() {
            return new QueryLimits() {
                @Override
                public void acquire(UUID tenantId, UUID userId) {
                    if (LIMIT_EXCEEDED.get()) {
                        throw new LimitExceededException("test limit");
                    }
                }

                @Override
                public void release(UUID tenantId, UUID userId) {
                }

                @Override
                public PartialResult evaluate(int rowsReturned, long bytes, boolean sourceTruncated,
                                              boolean sourcePartial, String sourceReason) {
                    return PartialResult.complete(rowsReturned, bytes);
                }

                @Override
                public <T> T runWithTimeout(java.util.function.Supplier<T> call) {
                    return call.get();
                }

                @Override
                public int maxRows() {
                    return com.cdagent.guard.QueryGuardProperties.DEFAULT_MAX_ROWS;
                }

                @Override
                public long maxBytes() {
                    return com.cdagent.guard.QueryGuardProperties.DEFAULT_MAX_BYTES;
                }
            };
        }
    }
}
