package com.cdagent.admin;

import com.cdagent.auth.PermissionCode;
import com.cdagent.auth.RequirePermission;
import com.cdagent.tenant.TenantContext;
import com.cdagent.tenant.TenantTransaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

@RestController
@RequestMapping("/api/admin/connection")
@RequirePermission(PermissionCode.CONNECTION_MANAGE)
public class AdminConnectionController {

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;

    public AdminConnectionController(JdbcClient jdbc, TenantTransaction tenantTransaction) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
    }

    @GetMapping
    public ConnectionStatus status() {
        return tenantTransaction.execute(TenantContext.requireTenantId(), () -> jdbc.sql("""
                select status, last_check_at from erp_connection
                where tenant_id = :tenant order by created_at limit 1
                """)
            .param("tenant", TenantContext.requireTenantId())
            .query((rs, rowNum) -> new ConnectionStatus(true, rs.getString("status"),
                rs.getObject("last_check_at", OffsetDateTime.class)))
            .optional()
            .orElse(new ConnectionStatus(false, "unconfigured", null)));
    }

    public record ConnectionStatus(boolean configured, String status, OffsetDateTime lastCheckAt) {
    }
}
