package com.cdagent.tenant;

import com.cdagent.audit.AuditEvent;
import com.cdagent.audit.AuditRepository;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TenantContextForgeryTest extends AbstractIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    AuditRepository auditRepository;

    @Test
    void ignoresForgedTenantHeaderAndParameter() throws Exception {
        Cookie cookie = loginCookie(mvc, "trial-a", "store_a", AuthFixtures.PASSWORD);

        mvc.perform(get("/api/me")
                .cookie(cookie)
                .header("X-Tenant-Id", AuthFixtures.TENANT_B.toString())
                .param("tenantId", AuthFixtures.TENANT_B.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tenantId").value(AuthFixtures.TENANT_A.toString()));

        List<AuditEvent> events = auditRepository.listEvents(AuthFixtures.TENANT_A);
        assertTrue(events.stream().anyMatch(event -> "security.tenant_claim_ignored".equals(event.action())),
            "伪造租户声明必须写审计");
    }

    @Test
    void rejectsForgedTenantWithoutSession() throws Exception {
        mvc.perform(get("/api/me")
                .header("X-Tenant-Id", AuthFixtures.TENANT_B.toString()))
            .andExpect(status().isUnauthorized());
    }
}
