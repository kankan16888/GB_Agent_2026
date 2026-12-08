package com.cdagent.admin;

import com.cdagent.audit.AuditChainVerifier;
import com.cdagent.audit.AuditRepository;
import com.cdagent.audit.AuditWriter;
import com.cdagent.auth.PermissionCode;
import com.cdagent.auth.RequirePermission;
import com.cdagent.tenant.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/audit")
@RequirePermission(PermissionCode.AUDIT_VIEW)
public class AdminAuditController {

    private final AuditRepository auditRepository;
    private final AuditChainVerifier auditChainVerifier;
    private final AuditWriter auditWriter;

    public AdminAuditController(AuditRepository auditRepository, AuditChainVerifier auditChainVerifier,
                                AuditWriter auditWriter) {
        this.auditRepository = auditRepository;
        this.auditChainVerifier = auditChainVerifier;
        this.auditWriter = auditWriter;
    }

    @GetMapping
    public AuditRepository.AuditPage query(
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "50") int size,
        @RequestParam(required = false) String action,
        @RequestParam(required = false) String from,
        @RequestParam(required = false) String to,
        HttpServletRequest request
    ) {
        int safeSize = Math.max(1, Math.min(size, 200));
        UUID tenantId = TenantContext.requireTenantId();
        UUID userId = TenantContext.requireUserId();

        AuditRepository.AuditPage result = auditRepository.query(
            tenantId, Math.max(page, 0), safeSize, action, parseInstant(from), parseInstant(to));

        auditWriter.append(tenantId, userId, "audit.viewed", "audit", null, "success",
            request.getRemoteAddr(), request.getHeader("User-Agent"), UUID.randomUUID().toString(), Map.of());
        return result;
    }

    @PostMapping("/verify")
    public AuditChainVerifier.VerifyResult verify() {
        return auditChainVerifier.verify(TenantContext.requireTenantId());
    }

    private static Instant parseInstant(String value) {
        return value == null || value.isBlank() ? null : Instant.parse(value);
    }
}
