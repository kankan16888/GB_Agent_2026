package com.cdagent.audit;

import com.cdagent.db.PostgresTestSupport;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuditQueryTest extends AbstractIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void storeManagerCannotViewAudit() throws Exception {
        Cookie cookie = loginCookie(mvc, "trial-a", "store_a", AuthFixtures.PASSWORD);

        mvc.perform(get("/api/admin/audit").cookie(cookie))
            .andExpect(status().isForbidden());
    }

    @Test
    void tenantAdminCanViewVerifyAndViewIsAudited() throws Exception {
        Cookie cookie = loginCookie(mvc, "trial-a", "admin_a", AuthFixtures.PASSWORD);
        long before = auditCount("audit.viewed");

        mvc.perform(get("/api/admin/audit").param("page", "0").param("size", "10").cookie(cookie))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items").isArray());

        assertTrue(auditCount("audit.viewed") > before, "audit.viewed must be recorded");

        mvc.perform(post("/api/admin/audit/verify").cookie(cookie).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.valid").value(true))
            .andExpect(jsonPath("$.firstBrokenAuditId").doesNotExist());
    }

    private static long auditCount(String action) {
        return JdbcClient.create(PostgresTestSupport.adminDataSource())
            .sql("select count(*) from audit.audit_events where action = :action")
            .param("action", action)
            .query(Long.class)
            .single();
    }
}
