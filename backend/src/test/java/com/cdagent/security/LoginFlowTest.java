package com.cdagent.security;

import com.cdagent.db.PostgresTestSupport;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LoginFlowTest extends AbstractIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void logsInAndReturnsTenantFromSessionOnly() throws Exception {
        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tenantCode\":\"trial-a\",\"username\":\"store_a\",\"password\":\""
                    + AuthFixtures.PASSWORD + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tenantId").value("11111111-1111-1111-1111-111111111111"))
            .andExpect(jsonPath("$.userId").value(AuthFixtures.STORE_A.toString()));
    }

    @Test
    void rejectsWrongPasswordAndAuditsFailure() throws Exception {
        long before = auditCount("login.failed");

        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tenantCode\":\"trial-a\",\"username\":\"store_a\",\"password\":\"wrong\"}"))
            .andExpect(status().isUnauthorized());

        assertTrue(auditCount("login.failed") > before, "login.failed must be audited");
    }

    @Test
    void meReturnsTenantRolesAndScope() throws Exception {
        Cookie cookie = loginCookie(mvc, "trial-a", "store_a", AuthFixtures.PASSWORD);

        mvc.perform(get("/api/me").cookie(cookie))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tenantId").value(AuthFixtures.TENANT_A.toString()))
            .andExpect(jsonPath("$.displayName").value("店长A"))
            .andExpect(jsonPath("$.roles[0]").value("store_manager"))
            .andExpect(jsonPath("$.scope.stores[0]").value("S001"));

        assertTrue(auditCount("login.succeeded") > 0, "login.succeeded must be audited");
    }

    @Test
    void logoutInvalidatesSessionAndAudits() throws Exception {
        Cookie cookie = loginCookie(mvc, "trial-a", "store_a", AuthFixtures.PASSWORD);
        long before = auditCount("logout");

        mvc.perform(post("/api/auth/logout").cookie(cookie).with(csrf()))
            .andExpect(status().isNoContent());

        mvc.perform(get("/api/me"))
            .andExpect(status().isUnauthorized());

        assertEquals(before + 1, auditCount("logout"), "logout must be audited once");
    }

    private static long auditCount(String action) {
        return JdbcClient.create(PostgresTestSupport.migratorDataSource())
            .sql("select count(*) from audit.audit_events where action = :action")
            .param("action", action)
            .query(Long.class)
            .single();
    }
}
