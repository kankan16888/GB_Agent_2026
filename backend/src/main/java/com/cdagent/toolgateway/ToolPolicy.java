package com.cdagent.toolgateway;

import com.cdagent.auth.AuthzService;
import com.cdagent.auth.PermissionCode;
import com.cdagent.auth.RoleCode;
import com.cdagent.tenant.TenantTransaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 工具网关的角色白名单与成本字段授权。角色来自服务端用户角色表，不来自请求体。
 */
@Component
public class ToolPolicy {

    private static final Set<String> ALLOWED_ROLES = new LinkedHashSet<>(Arrays.stream(RoleCode.values())
        .map(RoleCode::code)
        .toList());

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;
    private final AuthzService authzService;

    public ToolPolicy(JdbcClient jdbc, TenantTransaction tenantTransaction, AuthzService authzService) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
        this.authzService = authzService;
    }

    public Set<String> roles(UUID tenantId, UUID userId) {
        return tenantTransaction.execute(tenantId, () -> jdbc.sql("""
                select r.code
                from user_role ur
                join app_role r on r.id = ur.role_id and r.tenant_id = ur.tenant_id
                where ur.tenant_id = :tenant and ur.user_id = :user
                """)
            .param("tenant", tenantId)
            .param("user", userId)
            .query(String.class)
            .list()).stream().collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * 至少拥有一个已知租户角色才允许调用工具；无角色用户一律拒绝。
     */
    public void requireRole(Set<String> roles) {
        List<String> allowed = roles == null ? List.of() : roles.stream()
            .filter(ALLOWED_ROLES::contains)
            .toList();
        if (allowed.isEmpty()) {
            throw new AccessDeniedException("No role allowed to call tools");
        }
    }

    /**
     * 成本字段需要“角色授权 + 用户 is_cost_authorized”双重条件，复用 S1 的裁决。
     */
    public boolean canViewCost(UUID tenantId, UUID userId) {
        return authzService.hasPermission(tenantId, userId, PermissionCode.COST_VIEW);
    }
}
