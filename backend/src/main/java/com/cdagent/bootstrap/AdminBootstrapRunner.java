package com.cdagent.bootstrap;

import com.cdagent.audit.AuditWriter;
import com.cdagent.config.BootstrapProperties;
import com.cdagent.tenant.TenantTransaction;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * 仅在显式开启时创建租户管理员；密码从环境变量读取，不落库明文。
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final int MIN_PASSWORD_LENGTH = 12;

    private final BootstrapProperties properties;
    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;
    private final PasswordEncoder passwordEncoder;
    private final AuditWriter auditWriter;

    public AdminBootstrapRunner(BootstrapProperties properties, JdbcClient jdbc,
                                TenantTransaction tenantTransaction, PasswordEncoder passwordEncoder,
                                AuditWriter auditWriter) {
        this.properties = properties;
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
        this.passwordEncoder = passwordEncoder;
        this.auditWriter = auditWriter;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.enabled()) {
            return;
        }
        String tenantCode = require(properties.tenantCode(), "CDAGENT_BOOTSTRAP_TENANT_CODE");
        String username = require(properties.adminUsername(), "CDAGENT_BOOTSTRAP_ADMIN_USERNAME");
        String password = require(properties.adminPassword(), "CDAGENT_BOOTSTRAP_ADMIN_PASSWORD");
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                "CDAGENT_BOOTSTRAP_ADMIN_PASSWORD must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }

        UUID tenantId = jdbc.sql("select id from tenant where code = :code")
            .param("code", tenantCode)
            .query(UUID.class)
            .optional()
            .orElseThrow(() -> new IllegalStateException("Unknown bootstrap tenant: " + tenantCode));

        tenantTransaction.execute(tenantId, () -> {
            boolean exists = jdbc.sql("select exists(select 1 from app_user where tenant_id = :tenant and username = :username)")
                .param("tenant", tenantId)
                .param("username", username)
                .query(Boolean.class)
                .single();
            if (exists) {
                return null;
            }
            UUID userId = UUID.randomUUID();
            jdbc.sql("""
                    insert into app_user (id, tenant_id, username, display_name, password_hash, is_cost_authorized)
                    values (:id, :tenant, :username, :displayName, :passwordHash, true)
                    """)
                .param("id", userId)
                .param("tenant", tenantId)
                .param("username", username)
                .param("displayName", username)
                .param("passwordHash", passwordEncoder.encode(password))
                .update();
            UUID roleId = jdbc.sql("select id from app_role where tenant_id = :tenant and code = 'tenant_admin'")
                .param("tenant", tenantId)
                .query(UUID.class)
                .single();
            jdbc.sql("insert into user_role (tenant_id, user_id, role_id) values (:tenant, :user, :role)")
                .param("tenant", tenantId)
                .param("user", userId)
                .param("role", roleId)
                .update();
            auditWriter.append(tenantId, userId, "user.bootstrap", "user", userId.toString(), "success",
                null, "bootstrap", UUID.randomUUID().toString(), Map.of("username", username));
            return null;
        });
    }

    private static String require(String value, String key) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(key + " is required when bootstrap is enabled");
        }
        return value;
    }
}
