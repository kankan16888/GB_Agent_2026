package com.cdagent.admin;

import com.cdagent.db.PostgresTestSupport;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminUserApiTest extends AbstractIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void createUserBindsRolesAndScopeAndAudits() throws Exception {
        Cookie admin = loginCookie(mvc, "trial-a", "admin_a", AuthFixtures.PASSWORD);
        String username = "created_" + UUID.randomUUID().toString().substring(0, 8);

        MvcResult created = mvc.perform(post("/api/admin/users")
                .cookie(admin)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"%s","displayName":"新店长","password":"TestPassw0rd!",
                     "roleCodes":["store_manager"],"storeCodes":["S002"],"categoryCodes":[]}
                    """.formatted(username)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.username").value(username))
            .andExpect(jsonPath("$.roles[0]").value("store_manager"))
            .andExpect(jsonPath("$.stores[0]").value("S002"))
            .andReturn();

        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mvc.perform(put("/api/admin/users/{id}/roles", id)
                .cookie(admin)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roleCodes\":[\"regional_manager\"]}"))
            .andExpect(status().isNoContent());

        mvc.perform(put("/api/admin/users/{id}/scope", id)
                .cookie(admin)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"storeCodes\":[\"S001\"],\"categoryCodes\":[\"C100\"]}"))
            .andExpect(status().isNoContent());

        assertTrue(auditCount("user.created") > 0);
        assertTrue(auditCount("user.roles_changed") > 0);
        assertTrue(auditCount("scope.changed") > 0);
    }

    @Test
    void duplicateUsernameReturnsConflict() throws Exception {
        Cookie admin = loginCookie(mvc, "trial-a", "admin_a", AuthFixtures.PASSWORD);
        String username = "dup_" + UUID.randomUUID().toString().substring(0, 8);
        String body = """
            {"username":"%s","displayName":"重复","password":"TestPassw0rd!","roleCodes":["store_manager"],
             "storeCodes":[],"categoryCodes":[]}
            """.formatted(username);

        mvc.perform(post("/api/admin/users").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/admin/users").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isConflict());
    }

    @Test
    void crossTenantUserIdReturnsNotFound() throws Exception {
        Cookie admin = loginCookie(mvc, "trial-a", "admin_a", AuthFixtures.PASSWORD);

        mvc.perform(put("/api/admin/users/{id}/roles", AuthFixtures.STORE_B)
                .cookie(admin)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roleCodes\":[\"store_manager\"]}"))
            .andExpect(status().isNotFound());
    }

    @Test
    void storeManagerCannotManageUsersOrReadConnection() throws Exception {
        Cookie store = loginCookie(mvc, "trial-a", "store_a", AuthFixtures.PASSWORD);

        mvc.perform(get("/api/admin/users").cookie(store))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/connection").cookie(store))
            .andExpect(status().isForbidden());
    }

    @Test
    void adminReadsConnectionAndDisablesUser() throws Exception {
        Cookie admin = loginCookie(mvc, "trial-a", "admin_a", AuthFixtures.PASSWORD);

        mvc.perform(get("/api/admin/connection").cookie(admin))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.configured").value(false));

        String username = "disabled_" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult created = mvc.perform(post("/api/admin/users").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"username":"%s","displayName":"待停用","password":"TestPassw0rd!",
                     "roleCodes":["store_manager"],"storeCodes":[],"categoryCodes":[]}
                    """.formatted(username)))
            .andExpect(status().isCreated())
            .andReturn();
        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mvc.perform(post("/api/admin/users/{id}/disable", id).cookie(admin).with(csrf()))
            .andExpect(status().isNoContent());

        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tenantCode\":\"trial-a\",\"username\":\"" + username
                    + "\",\"password\":\"TestPassw0rd!\"}"))
            .andExpect(status().isUnauthorized());

        assertTrue(auditCount("user.disabled") > 0);
    }

    private static long auditCount(String action) {
        return JdbcClient.create(PostgresTestSupport.adminDataSource())
            .sql("select count(*) from audit.audit_events where action = :action")
            .param("action", action)
            .query(Long.class)
            .single();
    }
}
