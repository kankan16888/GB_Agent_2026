package com.cdagent.scope;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ScopeContextSignerTest {

    private static final String SIGNING_KEY = "0123456789abcdef0123456789abcdef";
    private static final UUID TENANT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TENANT_B = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private final ScopeContextSigner signer = new ScopeContextSigner(SIGNING_KEY);

    @Test
    void verifiesValidContext() {
        ScopeContext context = context(TENANT_A, Instant.now().plusSeconds(900));

        ScopeContext verified = signer.verify(signer.sign(context), TENANT_A);

        assertEquals(context.stores(), verified.stores());
        assertEquals(context.categories(), verified.categories());
        assertEquals(TENANT_A, verified.tenantId());
    }

    @Test
    void rejectsTamperedAndExpiredContext() {
        String token = signer.sign(context(TENANT_A, Instant.now().plusSeconds(900)));
        String[] parts = token.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String tamperedPayload = payload.replace("S001", "S003");
        String tampered = parts[0] + "."
            + Base64.getUrlEncoder().withoutPadding().encodeToString(tamperedPayload.getBytes(StandardCharsets.UTF_8))
            + "." + parts[2];

        assertThrows(ScopeTokenException.class, () -> signer.verify(tampered, TENANT_A));
        assertThrows(ScopeTokenException.class, () -> signer.verify(token, TENANT_B));
        assertThrows(ScopeTokenException.class,
            () -> signer.verify(signer.sign(context(TENANT_A, Instant.now().minusSeconds(60))), TENANT_A));
    }

    @Test
    void guardRejectsOutOfScopeStore() {
        ScopeGuard guard = new ScopeGuard();
        ScopeContext allowed = context(TENANT_A, Instant.now().plusSeconds(900));

        assertThrows(ScopeViolationException.class,
            () -> guard.requireWithin(allowed, List.of("S003"), List.of()));
        guard.requireWithin(allowed, List.of("S001"), List.of("C100"));
    }

    private static ScopeContext context(UUID tenantId, Instant expiresAt) {
        return new ScopeContext(tenantId, UUID.randomUUID(), List.of("S001"), List.of("C100", "C110"),
            Map.of("region", "EAST"), Instant.now(), expiresAt, ScopeContextSigner.KID);
    }
}
