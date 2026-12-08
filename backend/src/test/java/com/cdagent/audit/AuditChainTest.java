package com.cdagent.audit;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class AuditChainTest {

    @Test
    void chainsEventsAndDetectsFirstBrokenLink() {
        String h1 = AuditChain.next("GENESIS", "{\"action\":\"login.succeeded\"}");
        String h2 = AuditChain.next(h1, "{\"action\":\"scope.changed\"}");

        assertNotEquals(h1, h2);
        assertEquals(h1, AuditChain.next("GENESIS", "{\"action\":\"login.succeeded\"}"));
    }

    @Test
    void canonicalPayloadIsStableRegardlessOfDetailOrder() {
        UUID tenantId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        OffsetDateTime occurredAt = OffsetDateTime.parse("2026-12-09T02:00:00.123456Z");

        Map<String, Object> first = new LinkedHashMap<>();
        first.put("b", 2);
        first.put("a", 1);
        Map<String, Object> second = new LinkedHashMap<>();
        second.put("a", 1);
        second.put("b", 2);

        String left = AuditEvent.canonicalPayload(tenantId, null, "login.succeeded", "user", "u1",
            "success", "127.0.0.1", "ua", "trace-1", first, occurredAt);
        String right = AuditEvent.canonicalPayload(tenantId, null, "login.succeeded", "user", "u1",
            "success", "127.0.0.1", "ua", "trace-1", second, occurredAt);

        assertEquals(left, right);
    }
}
