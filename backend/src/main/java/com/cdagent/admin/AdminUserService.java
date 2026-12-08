package com.cdagent.admin;

import com.cdagent.audit.AuditWriter;
import com.cdagent.tenant.TenantTransaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AdminUserService {

    private static final int MIN_PASSWORD_LENGTH = 12;

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;
    private final PasswordEncoder passwordEncoder;
    private final AuditWriter auditWriter;

    public AdminUserService(JdbcClient jdbc, TenantTransaction tenantTransaction,
                            PasswordEncoder passwordEncoder, AuditWriter auditWriter) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
        this.passwordEncoder = passwordEncoder;
        this.auditWriter = auditWriter;
    }

    public List<UserSummary> list(UUID tenantId) {
        return tenantTransaction.execute(tenantId, () -> {
            Map<UUID, List<String>> roles = groupedCodes(tenantId, """
                select ur.user_id, r.code from user_role ur
                join app_role r on r.id = ur.role_id and r.tenant_id = ur.tenant_id
                where ur.tenant_id = :tenant order by r.code
                """);
            Map<UUID, List<String>> stores = groupedCodes(tenantId, """
                select uss.user_id, s.code from user_store_scope uss
                join store s on s.id = uss.store_id and s.tenant_id = uss.tenant_id
                where uss.tenant_id = :tenant order by s.code
                """);
            Map<UUID, List<String>> categories = groupedCodes(tenantId, """
                select ucs.user_id, c.code from user_category_scope ucs
                join category c on c.id = ucs.category_id and c.tenant_id = ucs.tenant_id
                where ucs.tenant_id = :tenant order by c.code
                """);

            return jdbc.sql("""
                    select id, username, display_name, status from app_user
                    where tenant_id = :tenant order by username
                    """)
                .param("tenant", tenantId)
                .query((rs, rowNum) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new UserSummary(id, rs.getString("username"), rs.getString("display_name"),
                        rs.getString("status"), roles.getOrDefault(id, List.of()),
                        stores.getOrDefault(id, List.of()), categories.getOrDefault(id, List.of()));
                })
                .list();
        });
    }

    public UserSummary create(UUID tenantId, UUID actorId, CreateCommand command) {
        validatePassword(command.password());
        if (command.username() == null || command.username().isBlank()) {
            throw new IllegalArgumentException("username is required");
        }
        return tenantTransaction.execute(tenantId, () -> {
            boolean exists = jdbc.sql(
                    "select exists(select 1 from app_user where tenant_id = :tenant and username = :username)")
                .param("tenant", tenantId)
                .param("username", command.username())
                .query(Boolean.class)
                .single();
            if (exists) {
                throw new DuplicateUsernameException(command.username());
            }

            UUID userId = UUID.randomUUID();
            jdbc.sql("""
                    insert into app_user (id, tenant_id, username, display_name, password_hash, status)
                    values (:id, :tenant, :username, :displayName, :passwordHash, 'active')
                    """)
                .param("id", userId)
                .param("tenant", tenantId)
                .param("username", command.username())
                .param("displayName", emptyTo(command.displayName(), command.username()))
                .param("passwordHash", passwordEncoder.encode(command.password()))
                .update();

            replaceRoles(tenantId, userId, command.roleCodes());
            replaceScope(tenantId, userId, command.storeCodes(), command.categoryCodes());

            auditWriter.append(tenantId, actorId, "user.created", "user", userId.toString(), "success",
                null, null, UUID.randomUUID().toString(),
                Map.of("username", command.username(), "roles", safe(command.roleCodes())));
            return load(tenantId, userId);
        });
    }

    public void updateRoles(UUID tenantId, UUID actorId, UUID userId, List<String> roleCodes) {
        tenantTransaction.execute(tenantId, () -> {
            UserSummary current = load(tenantId, userId);
            replaceRoles(tenantId, userId, roleCodes);
            auditWriter.append(tenantId, actorId, "user.roles_changed", "user", userId.toString(), "success",
                null, null, UUID.randomUUID().toString(),
                Map.of("oldRoles", current.roles(), "newRoles", safe(roleCodes)));
            return null;
        });
    }

    public void updateScope(UUID tenantId, UUID actorId, UUID userId, List<String> storeCodes,
                            List<String> categoryCodes) {
        tenantTransaction.execute(tenantId, () -> {
            UserSummary current = load(tenantId, userId);
            replaceScope(tenantId, userId, storeCodes, categoryCodes);
            auditWriter.append(tenantId, actorId, "scope.changed", "user", userId.toString(), "success",
                null, null, UUID.randomUUID().toString(),
                Map.of("oldStores", current.stores(), "newStores", safe(storeCodes),
                    "oldCategories", current.categories(), "newCategories", safe(categoryCodes)));
            return null;
        });
    }

    public void resetPassword(UUID tenantId, UUID actorId, UUID userId, String password) {
        validatePassword(password);
        tenantTransaction.execute(tenantId, () -> {
            load(tenantId, userId);
            jdbc.sql("update app_user set password_hash = :hash where tenant_id = :tenant and id = :id")
                .param("hash", passwordEncoder.encode(password))
                .param("tenant", tenantId)
                .param("id", userId)
                .update();
            auditWriter.append(tenantId, actorId, "user.password_reset", "user", userId.toString(), "success",
                null, null, UUID.randomUUID().toString(), Map.of());
            return null;
        });
    }

    public void disable(UUID tenantId, UUID actorId, UUID userId) {
        tenantTransaction.execute(tenantId, () -> {
            UserSummary current = load(tenantId, userId);
            jdbc.sql("update app_user set status = 'disabled' where tenant_id = :tenant and id = :id")
                .param("tenant", tenantId)
                .param("id", userId)
                .update();
            jdbc.sql("delete from spring_session where principal_name = :username")
                .param("username", current.username())
                .update();
            auditWriter.append(tenantId, actorId, "user.disabled", "user", userId.toString(), "success",
                null, null, UUID.randomUUID().toString(), Map.of("username", current.username()));
            return null;
        });
    }

    public ScopeOptions scopeOptions(UUID tenantId) {
        return tenantTransaction.execute(tenantId, () -> {
            List<Option> stores = jdbc.sql("select code, name from store where tenant_id = :tenant order by code")
                .param("tenant", tenantId)
                .query((rs, rowNum) -> new Option(rs.getString("code"), rs.getString("name")))
                .list();
            List<Option> categories = jdbc.sql(
                    "select code, name from category where tenant_id = :tenant order by code")
                .param("tenant", tenantId)
                .query((rs, rowNum) -> new Option(rs.getString("code"), rs.getString("name")))
                .list();
            return new ScopeOptions(stores, categories);
        });
    }

    private UserSummary load(UUID tenantId, UUID userId) {
        return jdbc.sql("""
                select id, username, display_name, status from app_user
                where tenant_id = :tenant and id = :id
                """)
            .param("tenant", tenantId)
            .param("id", userId)
            .query((rs, rowNum) -> new UserSummary(
                rs.getObject("id", UUID.class),
                rs.getString("username"),
                rs.getString("display_name"),
                rs.getString("status"),
                rolesOf(tenantId, userId),
                storesOf(tenantId, userId),
                categoriesOf(tenantId, userId)))
            .optional()
            .orElseThrow(UserNotFoundException::new);
    }

    private List<String> rolesOf(UUID tenantId, UUID userId) {
        return jdbc.sql("""
                select r.code from user_role ur
                join app_role r on r.id = ur.role_id and r.tenant_id = ur.tenant_id
                where ur.tenant_id = :tenant and ur.user_id = :user order by r.code
                """)
            .param("tenant", tenantId)
            .param("user", userId)
            .query(String.class)
            .list();
    }

    private List<String> storesOf(UUID tenantId, UUID userId) {
        return jdbc.sql("""
                select s.code from user_store_scope uss
                join store s on s.id = uss.store_id and s.tenant_id = uss.tenant_id
                where uss.tenant_id = :tenant and uss.user_id = :user order by s.code
                """)
            .param("tenant", tenantId)
            .param("user", userId)
            .query(String.class)
            .list();
    }

    private List<String> categoriesOf(UUID tenantId, UUID userId) {
        return jdbc.sql("""
                select c.code from user_category_scope ucs
                join category c on c.id = ucs.category_id and c.tenant_id = ucs.tenant_id
                where ucs.tenant_id = :tenant and ucs.user_id = :user order by c.code
                """)
            .param("tenant", tenantId)
            .param("user", userId)
            .query(String.class)
            .list();
    }

    private void replaceRoles(UUID tenantId, UUID userId, List<String> roleCodes) {
        List<UUID> roleIds = new ArrayList<>();
        for (String code : new LinkedHashSet<>(safe(roleCodes))) {
            UUID roleId = jdbc.sql("select id from app_role where tenant_id = :tenant and code = :code")
                .param("tenant", tenantId)
                .param("code", code)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Unknown role: " + code));
            roleIds.add(roleId);
        }

        jdbc.sql("delete from user_role where tenant_id = :tenant and user_id = :user")
            .param("tenant", tenantId)
            .param("user", userId)
            .update();
        for (UUID roleId : roleIds) {
            jdbc.sql("insert into user_role (tenant_id, user_id, role_id) values (:tenant, :user, :role)")
                .param("tenant", tenantId)
                .param("user", userId)
                .param("role", roleId)
                .update();
        }
    }

    private void replaceScope(UUID tenantId, UUID userId, List<String> storeCodes, List<String> categoryCodes) {
        List<UUID> storeIds = resolveCodes(tenantId, "store", storeCodes, "store");
        List<UUID> categoryIds = resolveCodes(tenantId, "category", categoryCodes, "category");

        jdbc.sql("delete from user_store_scope where tenant_id = :tenant and user_id = :user")
            .param("tenant", tenantId)
            .param("user", userId)
            .update();
        for (UUID storeId : storeIds) {
            jdbc.sql("insert into user_store_scope (tenant_id, user_id, store_id) values (:tenant, :user, :store)")
                .param("tenant", tenantId)
                .param("user", userId)
                .param("store", storeId)
                .update();
        }

        jdbc.sql("delete from user_category_scope where tenant_id = :tenant and user_id = :user")
            .param("tenant", tenantId)
            .param("user", userId)
            .update();
        for (UUID categoryId : categoryIds) {
            jdbc.sql("insert into user_category_scope (tenant_id, user_id, category_id) values (:tenant, :user, :category)")
                .param("tenant", tenantId)
                .param("user", userId)
                .param("category", categoryId)
                .update();
        }
    }

    private List<UUID> resolveCodes(UUID tenantId, String table, List<String> codes, String label) {
        List<UUID> ids = new ArrayList<>();
        for (String code : new LinkedHashSet<>(safe(codes))) {
            UUID id = jdbc.sql("select id from " + table + " where tenant_id = :tenant and code = :code")
                .param("tenant", tenantId)
                .param("code", code)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Unknown " + label + ": " + code));
            ids.add(id);
        }
        return ids;
    }

    private Map<UUID, List<String>> groupedCodes(UUID tenantId, String sql) {
        Map<UUID, List<String>> grouped = new LinkedHashMap<>();
        jdbc.sql(sql)
            .param("tenant", tenantId)
            .query((rs, rowNum) -> Map.entry(rs.getObject(1, UUID.class), rs.getString(2)))
            .list()
            .forEach(entry -> grouped.computeIfAbsent(entry.getKey(), key -> new ArrayList<>()).add(entry.getValue()));
        return grouped;
    }

    private static void validatePassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
    }

    private static List<String> safe(List<String> values) {
        return values == null ? List.of() : values;
    }

    private static String emptyTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    public record UserSummary(UUID id, String username, String displayName, String status,
                              List<String> roles, List<String> stores, List<String> categories) {
    }

    public record CreateCommand(String username, String displayName, String password,
                                List<String> roleCodes, List<String> storeCodes, List<String> categoryCodes) {
    }

    public record Option(String code, String name) {
    }

    public record ScopeOptions(List<Option> stores, List<Option> categories) {
    }
}
