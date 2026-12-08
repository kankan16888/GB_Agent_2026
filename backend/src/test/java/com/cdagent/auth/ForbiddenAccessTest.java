package com.cdagent.auth;

import com.cdagent.db.PostgresTestSupport;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ForbiddenAccessTest extends AbstractIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void storeManagerCannotListUsersAndIsAudited() throws Exception {
        Cookie cookie = loginCookie(mvc, "trial-a", "store_a", AuthFixtures.PASSWORD);
        long before = auditCount("security.forbidden");

        mvc.perform(get("/api/admin/users").cookie(cookie))
            .andExpect(status().isForbidden());

        assertTrue(auditCount("security.forbidden") > before, "forbidden access must be audited");
    }

    @Test
    void tenantAdminCanListUsers() throws Exception {
        Cookie cookie = loginCookie(mvc, "trial-a", "admin_a", AuthFixtures.PASSWORD);

        mvc.perform(get("/api/admin/users").cookie(cookie))
            .andExpect(status().isOk());
    }

    private static long auditCount(String action) {
        return JdbcClient.create(PostgresTestSupport.migratorDataSource())
            .sql("select count(*) from audit.audit_events where action = :action")
            .param("action", action)
            .query(Long.class)
            .single();
    }
}
