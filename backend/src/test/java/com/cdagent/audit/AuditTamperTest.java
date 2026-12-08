package com.cdagent.audit;

import com.cdagent.db.PostgresTestSupport;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditTamperTest extends AbstractIntegrationTest {

    @Autowired
    AuditWriter auditWriter;

    @Autowired
    AuditChainVerifier verifier;

    @Test
    void tamperingWithAnEventBreaksTheChainAtThatEvent() {
        String marker = "test.tamper." + UUID.randomUUID();
        auditWriter.append(AuthFixtures.TENANT_A, null, marker + ".1", "test", "1", "success",
            null, null, marker, Map.of("step", 1));
        auditWriter.append(AuthFixtures.TENANT_A, null, marker + ".2", "test", "2", "success",
            null, null, marker, Map.of("step", 2));
        auditWriter.append(AuthFixtures.TENANT_A, null, marker + ".3", "test", "3", "success",
            null, null, marker, Map.of("step", 3));

        assertTrue(verifier.verify(AuthFixtures.TENANT_A).valid(), "fresh chain must be valid");

        JdbcClient admin = JdbcClient.create(PostgresTestSupport.adminDataSource());
        List<Long> ids = admin.sql(
                "select audit_id from audit.audit_events where trace_id = :trace order by audit_id")
            .param("trace", marker)
            .query(Long.class)
            .list();
        assertEquals(3, ids.size());
        long secondId = ids.get(1);
        String originalDetail = admin.sql("select detail::text from audit.audit_events where audit_id = :id")
            .param("id", secondId)
            .query(String.class)
            .single();

        assertThrows(DataAccessException.class, () -> admin.sql(
                "update audit.audit_events set result = result where audit_id = :id")
            .param("id", secondId)
            .update(), "append-only trigger must reject updates");

        try {
            admin.sql("alter table audit.audit_events disable trigger audit_events_no_mutation").update();
            admin.sql("update audit.audit_events set detail = cast('{\"tampered\":true}' as jsonb) where audit_id = :id")
                .param("id", secondId)
                .update();

            AuditChainVerifier.VerifyResult result = verifier.verify(AuthFixtures.TENANT_A);
            assertFalse(result.valid(), "tampered chain must be invalid");
            assertEquals(secondId, result.firstBrokenAuditId(), "first broken link must be the tampered event");
        } finally {
            admin.sql("update audit.audit_events set detail = cast(:detail as jsonb) where audit_id = :id")
                .param("detail", originalDetail)
                .param("id", secondId)
                .update();
            admin.sql("alter table audit.audit_events enable trigger audit_events_no_mutation").update();
        }

        assertTrue(verifier.verify(AuthFixtures.TENANT_A).valid(), "restored chain must be valid again");
    }
}
