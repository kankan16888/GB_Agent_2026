package com.cdagent.integration;

import com.cdagent.db.PostgresTestSupport;
import com.cdagent.dictionary.DictionaryBundle;
import com.cdagent.dictionary.DictionaryService;
import com.cdagent.erp.ErpConnectionRepository;
import com.cdagent.erp.SecretCipher;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import com.cdagent.tenant.TenantContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.net.URI;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T4 完整网关真实联调（环境变量门控）：HTTP 入口 → 会话租户/范围 → 数据库字典
 * → 凭据解密 → 真实 Bos → 脱敏 → 审计落库。
 *
 * <p>需要 BOS_BASE_URL、BOS_APPKEY、BOS_APPSECRET、BOS_ENVELOPE（默认 v08）。
 * 使用独立租户 live-bos，避免与其他集成测试的范围/字典互相影响。</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "BOS_BASE_URL", matches = ".+")
class ToolGatewayLiveBosTest extends AbstractIntegrationTest {

    private static final UUID TENANT_LIVE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID USER_LIVE = UUID.fromString("a7000000-0000-0000-0000-000000000318");
    private static final UUID ROLE_LIVE = UUID.fromString("a1000000-0000-0000-0000-000000000318");
    private static final UUID STORE_LIVE = UUID.fromString("a5000000-0000-0000-0000-000000000318");
    private static final UUID CATEGORY_LIVE = UUID.fromString("a6000000-0000-0000-0000-000000000398");
    private static final String TENANT_CODE = "live-bos";
    private static final String USERNAME = "live_bos";
    private static final String STORE_CODE = "318";
    private static final String CATEGORY_CODE = "3098";
    private static final String ITEM_TABLE = "M_RETAILITEM";
    private static final List<String> ITEM_COLUMNS = List.of(
        "M_RETAIL_ID;C_STORE_ID", "M_PRODUCT_ID;M_DIM1_ID", "M_RETAIL_ID;BILLDATE",
        "M_RETAIL_ID;RETAILBILLTYPE", "QTY", "TOT_AMT_LIST", "TOT_AMT_ACTUAL",
        "ISACTIVE", "M_RETAIL_ID");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private DictionaryService dictionaryService;

    @Autowired
    private ErpConnectionRepository connectionRepository;

    @Autowired
    private SecretCipher secretCipher;

    @DynamicPropertySource
    static void bosAllowedHost(DynamicPropertyRegistry registry) {
        String baseUrl = System.getenv("BOS_BASE_URL");
        if (baseUrl != null && !baseUrl.isBlank()) {
            String host = URI.create(baseUrl).getHost();
            registry.add("cdagent.erp.allowed-hosts", () -> host);
        }
    }

    @BeforeEach
    void seedLiveTenant() throws Exception {
        seedTenantRow();
        seedScopeAndUser();
        dictionaryService.importVersion(TENANT_LIVE, new DictionaryBundle(
            "live-bos-" + UUID.randomUUID(), "live-bos", List.of(
            new DictionaryBundle.TableEntry(1, ITEM_TABLE, "零售明细", "retail", "live", "", "ok", "",
                List.of(
                    field("ID"), field("M_RETAIL_ID"), field("M_PRODUCT_ID"), field("QTY"),
                    field("TOT_AMT_LIST"), field("TOT_AMT_ACTUAL"), field("ISACTIVE"))))));
        saveConnection();
    }

    @Test
    void pingThroughGatewaySucceeds() throws Exception {
        mvc.perform(post("/api/tools/erp.ping").with(csrf())
                .cookie(loginCookie(mvc, TENANT_CODE, USERNAME, AuthFixtures.PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ok"))
            .andExpect(jsonPath("$.data.ok").value(true));
    }

    @Test
    void queryThroughGatewayReturnsScopedRowsAndWritesAudit() throws Exception {
        MvcResult result = mvc.perform(post("/api/tools/erp.query").with(csrf())
                .cookie(loginCookie(mvc, TENANT_CODE, USERNAME, AuthFixtures.PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "table", ITEM_TABLE,
                    "columns", ITEM_COLUMNS,
                    "page_size", 20)))
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ok"))
            .andReturn();

        Map<String, Object> body = objectMapper.readValue(
            result.getResponse().getContentAsString(), new TypeReference<>() {
            });
        assertEquals(20, body.get("rows"));
        Map<?, ?> data = (Map<?, ?>) body.get("data");
        List<?> rows = (List<?>) data.get("rows");
        assertFalse(rows.isEmpty(), "scoped query must return rows");
        for (Object item : rows) {
            Map<?, ?> row = (Map<?, ?>) item;
            assertEquals(STORE_CODE, String.valueOf(row.get("M_RETAIL_ID;C_STORE_ID")));
            assertEquals(CATEGORY_CODE, String.valueOf(row.get("M_PRODUCT_ID;M_DIM1_ID")));
            assertTrue(row.containsKey("M_RETAIL_ID;RETAILBILLTYPE"));
        }

        String detail = JdbcClient.create(PostgresTestSupport.adminDataSource())
            .sql("select detail::text from audit.audit_events "
                + "where tenant_id = :tenant and action = 'tool.call' order by audit_id desc limit 1")
            .param("tenant", TENANT_LIVE)
            .query(String.class)
            .single();
        assertTrue(detail.contains("M_RETAILITEM"), "audit must record table name");
        assertTrue(detail.contains("tool_call_id"), "audit must record tool_call_id");
    }

    @Test
    void outOfScopeCategoryIsForbiddenAndAudited() throws Exception {
        long before = scopeViolations();

        mvc.perform(post("/api/tools/erp.query").with(csrf())
                .cookie(loginCookie(mvc, TENANT_CODE, USERNAME, AuthFixtures.PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "table", ITEM_TABLE,
                    "columns", ITEM_COLUMNS,
                    "filters", Map.of("M_PRODUCT_ID;M_DIM1_ID", "999999"))))
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error").value("scope_violation"));

        assertTrue(scopeViolations() > before, "scope violation must be audited");
    }

    private static DictionaryBundle.FieldEntry field(String code) {
        return new DictionaryBundle.FieldEntry("检索用字段", code, code, "字符串", "", "", "", false, false);
    }

    private void seedTenantRow() {
        JdbcClient.create(PostgresTestSupport.adminDataSource()).sql("""
                insert into tenant (id, code, name) values (:id, :code, :name)
                on conflict (code) do nothing
                """)
            .param("id", TENANT_LIVE)
            .param("code", TENANT_CODE)
            .param("name", "真实联调租户")
            .update();
    }

    private void seedScopeAndUser() throws SQLException {
        String hash = new BCryptPasswordEncoder().encode(AuthFixtures.PASSWORD);
        try (Connection connection = PostgresTestSupport.dataSource().getConnection()) {
            connection.setAutoCommit(false);
            try {
                setTenant(connection);
                execute(connection, """
                    insert into app_role (id, tenant_id, code, name)
                    values (?, ?, 'merchandise_specialist', '商品专员')
                    on conflict (tenant_id, code) do nothing
                    """, ROLE_LIVE, TENANT_LIVE);
                execute(connection, """
                    insert into app_user
                      (id, tenant_id, username, display_name, password_hash, is_cost_authorized)
                    values (?, ?, ?, ?, ?, false)
                    on conflict (tenant_id, username) do nothing
                    """, USER_LIVE, TENANT_LIVE, USERNAME, "真实联调用户", hash);
                execute(connection, """
                    insert into store (id, tenant_id, code, name, region_code, region_name)
                    values (?, ?, ?, ?, 'LIVE', '真实联调')
                    on conflict (tenant_id, code) do nothing
                    """, STORE_LIVE, TENANT_LIVE, STORE_CODE, "真实门店318");
                execute(connection, """
                    insert into category (id, tenant_id, code, name, parent_id, level, path)
                    values (?, ?, ?, ?, null, 1, ?)
                    on conflict (tenant_id, code) do nothing
                    """, CATEGORY_LIVE, TENANT_LIVE, CATEGORY_CODE, "真实品类3098", CATEGORY_CODE);
                execute(connection, """
                    insert into user_role (tenant_id, user_id, role_id) values (?, ?, ?)
                    on conflict (user_id, role_id) do nothing
                    """, TENANT_LIVE, USER_LIVE, ROLE_LIVE);
                execute(connection, """
                    insert into user_store_scope (tenant_id, user_id, store_id) values (?, ?, ?)
                    on conflict (user_id, store_id) do nothing
                    """, TENANT_LIVE, USER_LIVE, STORE_LIVE);
                execute(connection, """
                    insert into user_category_scope (tenant_id, user_id, category_id) values (?, ?, ?)
                    on conflict (user_id, category_id) do nothing
                    """, TENANT_LIVE, USER_LIVE, CATEGORY_LIVE);
                connection.commit();
            } catch (Exception e) {
                connection.rollback();
                throw e;
            }
        }
    }

    private void saveConnection() {
        String baseUrl = requireEnv("BOS_BASE_URL");
        String appkey = requireEnv("BOS_APPKEY");
        String secret = requireEnv("BOS_APPSECRET");
        String envelope = System.getenv().getOrDefault("BOS_ENVELOPE", "v08");
        byte[] ciphertext = secretCipher.encrypt(secret);

        TenantContext.set(TENANT_LIVE, USER_LIVE);
        try {
            connectionRepository.save(new ErpConnectionRepository.ErpConnectionInput(
                "live-bos", baseUrl, appkey, ciphertext, envelope, null, null,
                500, 60_000, 240, dictionaryService.activeVersion(TENANT_LIVE), "connected"));
        } finally {
            TenantContext.clear();
        }
    }

    private long scopeViolations() {        return JdbcClient.create(PostgresTestSupport.adminDataSource())
            .sql("select count(*) from audit.audit_events "
                + "where tenant_id = :tenant and action = 'security.scope_violation'")
            .param("tenant", TENANT_LIVE)
            .query(Long.class)
            .single();
    }

    private static void setTenant(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "select set_config('app.tenant_id', ?, true)")) {
            statement.setString(1, TENANT_LIVE.toString());
            statement.execute();
        }
    }

    private static void execute(Connection connection, String sql, Object... params) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                statement.setObject(i + 1, params[i]);
            }
            statement.executeUpdate();
        }
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("missing environment variable " + name);
        }
        return value;
    }
}
