package com.cdagent.testsupport;

import com.cdagent.db.PostgresTestSupport;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.UUID;

/**
 * 测试固定账号。V2 不写入用户；此处以应用账号在租户事务内幂等插入，供集成测试使用。
 */
public final class AuthFixtures {

    public static final String PASSWORD = "TestPassw0rd!";
    public static final UUID TENANT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    public static final UUID TENANT_B = UUID.fromString("22222222-2222-2222-2222-222222222222");

    public static final UUID STORE_A = UUID.fromString("a7000000-0000-0000-0000-000000000001");
    public static final UUID REGION_A = UUID.fromString("a7000000-0000-0000-0000-000000000002");
    public static final UUID MERCH_A = UUID.fromString("a7000000-0000-0000-0000-000000000003");
    public static final UUID SPECIALIST_A = UUID.fromString("a7000000-0000-0000-0000-000000000004");
    public static final UUID ADMIN_A = UUID.fromString("a7000000-0000-0000-0000-000000000005");
    public static final UUID NOSCOPE_A = UUID.fromString("a7000000-0000-0000-0000-000000000006");
    public static final UUID STORE_B = UUID.fromString("b7000000-0000-0000-0000-000000000001");
    public static final UUID ADMIN_B = UUID.fromString("b7000000-0000-0000-0000-000000000002");

    private static final UUID ROLE_STORE_MANAGER_A = UUID.fromString("a1000000-0000-0000-0000-000000000001");
    private static final UUID ROLE_REGIONAL_MANAGER_A = UUID.fromString("a1000000-0000-0000-0000-000000000002");
    private static final UUID ROLE_MERCH_MANAGER_A = UUID.fromString("a1000000-0000-0000-0000-000000000003");
    private static final UUID ROLE_SPECIALIST_A = UUID.fromString("a1000000-0000-0000-0000-000000000004");
    private static final UUID ROLE_TENANT_ADMIN_A = UUID.fromString("a1000000-0000-0000-0000-000000000005");
    private static final UUID ROLE_STORE_MANAGER_B = UUID.fromString("b1000000-0000-0000-0000-000000000001");
    private static final UUID ROLE_TENANT_ADMIN_B = UUID.fromString("b1000000-0000-0000-0000-000000000005");

    private static final UUID STORE_S001 = UUID.fromString("a5000000-0000-0000-0000-000000000001");
    private static final UUID STORE_S101 = UUID.fromString("b5000000-0000-0000-0000-000000000001");
    private static final UUID CATEGORY_C100 = UUID.fromString("a6000000-0000-0000-0000-000000000001");
    private static final UUID CATEGORY_C110 = UUID.fromString("a6000000-0000-0000-0000-000000000002");

    private AuthFixtures() {
    }

    public static void seed() {
        DataSource dataSource = PostgresTestSupport.dataSource();
        String hash = new BCryptPasswordEncoder().encode(PASSWORD);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                seedTenantA(connection, hash);
                connection.commit();
            } catch (Exception e) {
                connection.rollback();
                throw e;
            }
        } catch (Exception e) {
            throw new IllegalStateException("Cannot seed auth fixtures", e);
        }

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                seedTenantB(connection, hash);
                connection.commit();
            } catch (Exception e) {
                connection.rollback();
                throw e;
            }
        } catch (Exception e) {
            throw new IllegalStateException("Cannot seed auth fixtures", e);
        }
    }

    private static void seedTenantA(Connection connection, String hash) throws Exception {
        setTenant(connection, TENANT_A);
        insertUser(connection, STORE_A, TENANT_A, "store_a", "店长A", hash);
        insertUser(connection, REGION_A, TENANT_A, "region_a", "区域经理A", hash);
        insertUser(connection, MERCH_A, TENANT_A, "merch_a", "商品主管A", hash);
        insertUser(connection, SPECIALIST_A, TENANT_A, "specialist_a", "商品专员A", hash);
        insertUser(connection, ADMIN_A, TENANT_A, "admin_a", "管理员A", hash);
        insertUser(connection, NOSCOPE_A, TENANT_A, "noscope_a", "无范围用户A", hash);

        insertUserRole(connection, TENANT_A, STORE_A, ROLE_STORE_MANAGER_A);
        insertUserRole(connection, TENANT_A, REGION_A, ROLE_REGIONAL_MANAGER_A);
        insertUserRole(connection, TENANT_A, MERCH_A, ROLE_MERCH_MANAGER_A);
        insertUserRole(connection, TENANT_A, SPECIALIST_A, ROLE_SPECIALIST_A);
        insertUserRole(connection, TENANT_A, ADMIN_A, ROLE_TENANT_ADMIN_A);

        insertUserStore(connection, TENANT_A, STORE_A, STORE_S001);
        insertUserStore(connection, TENANT_A, SPECIALIST_A, STORE_S001);
        insertUserRegion(connection, TENANT_A, REGION_A, "EAST");
        insertUserCategory(connection, TENANT_A, MERCH_A, CATEGORY_C100);
        insertUserCategory(connection, TENANT_A, SPECIALIST_A, CATEGORY_C110);
    }

    private static void seedTenantB(Connection connection, String hash) throws Exception {
        setTenant(connection, TENANT_B);
        insertUser(connection, STORE_B, TENANT_B, "store_b", "店长B", hash);
        insertUser(connection, ADMIN_B, TENANT_B, "admin_b", "管理员B", hash);
        insertUserRole(connection, TENANT_B, STORE_B, ROLE_STORE_MANAGER_B);
        insertUserRole(connection, TENANT_B, ADMIN_B, ROLE_TENANT_ADMIN_B);
        insertUserStore(connection, TENANT_B, STORE_B, STORE_S101);
    }

    private static void setTenant(Connection connection, UUID tenantId) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
            statement.setString(1, tenantId.toString());
            statement.execute();
        }
    }

    private static void insertUser(Connection connection, UUID id, UUID tenantId, String username,
                                   String displayName, String hash) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                insert into app_user (id, tenant_id, username, display_name, password_hash, is_cost_authorized)
                values (?, ?, ?, ?, ?, true)
                on conflict (tenant_id, username) do nothing
                """)) {
            statement.setObject(1, id);
            statement.setObject(2, tenantId);
            statement.setString(3, username);
            statement.setString(4, displayName);
            statement.setString(5, hash);
            statement.executeUpdate();
        }
    }

    private static void insertUserRole(Connection connection, UUID tenantId, UUID userId, UUID roleId) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                insert into user_role (tenant_id, user_id, role_id) values (?, ?, ?)
                on conflict (user_id, role_id) do nothing
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, userId);
            statement.setObject(3, roleId);
            statement.executeUpdate();
        }
    }

    private static void insertUserStore(Connection connection, UUID tenantId, UUID userId, UUID storeId)
        throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                insert into user_store_scope (tenant_id, user_id, store_id) values (?, ?, ?)
                on conflict (user_id, store_id) do nothing
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, userId);
            statement.setObject(3, storeId);
            statement.executeUpdate();
        }
    }

    private static void insertUserCategory(Connection connection, UUID tenantId, UUID userId, UUID categoryId)
        throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                insert into user_category_scope (tenant_id, user_id, category_id) values (?, ?, ?)
                on conflict (user_id, category_id) do nothing
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, userId);
            statement.setObject(3, categoryId);
            statement.executeUpdate();
        }
    }

    private static void insertUserRegion(Connection connection, UUID tenantId, UUID userId, String regionCode)
        throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                insert into user_region_scope (tenant_id, user_id, region_code) values (?, ?, ?)
                on conflict (user_id, region_code) do nothing
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, userId);
            statement.setString(3, regionCode);
            statement.executeUpdate();
        }
    }
}
