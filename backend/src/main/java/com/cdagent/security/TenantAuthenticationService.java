package com.cdagent.security;

import com.cdagent.tenant.TenantTransaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * 登录认证：先按租户编码解析租户，再按 (tenant_id, username) 校验口令。
 * 失败不区分“租户不存在 / 用户不存在 / 密码错误”。
 */
@Service
public class TenantAuthenticationService {

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;
    private final PasswordEncoder passwordEncoder;

    public TenantAuthenticationService(JdbcClient jdbc, TenantTransaction tenantTransaction,
                                       PasswordEncoder passwordEncoder) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
        this.passwordEncoder = passwordEncoder;
    }

    public LoginOutcome authenticate(String tenantCode, String username, String password) {
        Optional<UUID> tenantId = jdbc.sql("select id from tenant where code = :code and status = 'active'")
            .param("code", tenantCode)
            .query(UUID.class)
            .optional();
        if (tenantId.isEmpty()) {
            return new LoginOutcome(null, null);
        }

        UUID tenant = tenantId.get();
        Optional<AuthenticatedUser> user = tenantTransaction.execute(tenant, () -> jdbc.sql("""
                select id, username, display_name, password_hash, status
                from app_user
                where tenant_id = :tenant and username = :username
                """)
            .param("tenant", tenant)
            .param("username", username)
            .query((rs, rowNum) -> new AuthenticatedUser(
                rs.getObject("id", UUID.class),
                rs.getString("username"),
                rs.getString("display_name"),
                rs.getString("password_hash"),
                rs.getString("status")))
            .optional());

        if (user.isEmpty() || !"active".equals(user.get().status())
            || !passwordEncoder.matches(password, user.get().passwordHash())) {
            return new LoginOutcome(tenant, null);
        }
        return new LoginOutcome(tenant, user.get());
    }

    public record AuthenticatedUser(UUID id, String username, String displayName, String passwordHash, String status) {
    }

    public record LoginOutcome(UUID tenantId, AuthenticatedUser user) {
        public boolean succeeded() {
            return user != null;
        }
    }
}
