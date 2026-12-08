package com.cdagent.scope;

import com.cdagent.tenant.TenantContext;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

@Service
public class ScopeService {

    private final ScopeResolver scopeResolver;

    public ScopeService(ScopeResolver scopeResolver) {
        this.scopeResolver = scopeResolver;
    }

    public ScopeContext resolve(UUID tenantId, UUID userId) {
        ScopeResolver.ResolvedScope resolved = scopeResolver.resolve(tenantId, userId);
        Instant issuedAt = Instant.now();
        return new ScopeContext(tenantId, userId, resolved.stores(), resolved.categories(), Map.of(),
            issuedAt, issuedAt.plus(15, ChronoUnit.MINUTES), ScopeContextSigner.KID);
    }

    public ScopeContext resolveCurrent() {
        return resolve(TenantContext.requireTenantId(), TenantContext.requireUserId());
    }
}
