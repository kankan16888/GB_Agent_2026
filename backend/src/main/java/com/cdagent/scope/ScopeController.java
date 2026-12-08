package com.cdagent.scope;

import com.cdagent.audit.AuditWriter;
import com.cdagent.tenant.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class ScopeController {

    private final ScopeService scopeService;
    private final ScopeGuard scopeGuard;
    private final AuditWriter auditWriter;

    public ScopeController(ScopeService scopeService, ScopeGuard scopeGuard, AuditWriter auditWriter) {
        this.scopeService = scopeService;
        this.scopeGuard = scopeGuard;
        this.auditWriter = auditWriter;
    }

    @GetMapping("/api/me/scope")
    public ScopeResponse current() {
        ScopeContext context = scopeService.resolveCurrent();
        return new ScopeResponse(context.stores(), context.categories(), context.expiresAt());
    }

    @PostMapping("/api/scope/validate")
    public ResponseEntity<Map<String, Object>> validate(@RequestBody ValidateRequest request,
                                                        HttpServletRequest httpRequest) {
        ScopeContext context = scopeService.resolveCurrent();
        try {
            scopeGuard.requireWithin(context, request.stores(), request.categories());
            return ResponseEntity.ok(Map.of("allowed", true));
        } catch (ScopeViolationException e) {
            auditWriter.append(TenantContext.requireTenantId(), TenantContext.requireUserId(),
                "security.scope_violation", "scope", null, "denied",
                httpRequest.getRemoteAddr(), httpRequest.getHeader("User-Agent"),
                UUID.randomUUID().toString(),
                Map.of("stores", request.stores() == null ? List.of() : request.stores(),
                    "categories", request.categories() == null ? List.of() : request.categories()));
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "scope_violation"));
        }
    }

    public record ScopeResponse(List<String> stores, List<String> categories, Instant expiresAt) {
    }

    public record ValidateRequest(List<String> stores, List<String> categories) {
    }
}
