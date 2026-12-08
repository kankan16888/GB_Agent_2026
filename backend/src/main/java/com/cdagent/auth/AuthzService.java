package com.cdagent.auth;

import com.cdagent.tenant.TenantTransaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * 权限裁决只在后端执行。COST_VIEW 需要“角色授权 + 用户 is_cost_authorized”双重条件。
 */
@Service
public class AuthzService {

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;

    public AuthzService(JdbcClient jdbc, TenantTransaction tenantTransaction) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
    }

    public boolean hasPermission(UUID tenantId, UUID userId, PermissionCode permission) {
        return tenantTransaction.execute(tenantId, () -> {
            boolean roleGranted = jdbc.sql("""
                    select exists(
                      select 1 from user_role ur
                      join role_permission rp on rp.role_id = ur.role_id and rp.tenant_id = ur.tenant_id
                      where ur.tenant_id = :tenant and ur.user_id = :user and rp.permission_code = :permission
                    )
                    """)
                .param("tenant", tenantId)
                .param("user", userId)
                .param("permission", permission.name())
                .query(Boolean.class)
                .single();
            if (!roleGranted) {
                return false;
            }
            if (permission == PermissionCode.COST_VIEW) {
                return jdbc.sql("select is_cost_authorized from app_user where tenant_id = :tenant and id = :user")
                    .param("tenant", tenantId)
                    .param("user", userId)
                    .query(Boolean.class)
                    .single();
            }
            return true;
        });
    }

    public void requireAny(UUID tenantId, UUID userId, PermissionCode... permissions) {
        for (PermissionCode permission : permissions) {
            if (hasPermission(tenantId, userId, permission)) {
                return;
            }
        }
        throw new AccessDeniedException("Missing required permission");
    }
}
