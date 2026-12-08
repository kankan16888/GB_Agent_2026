package com.cdagent.db;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

/**
 * RLS 测试支撑：用应用账号在指定租户会话下执行查询，或故意越权写入。
 */
abstract class RlsTestSupport {

    protected static final UUID TENANT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    protected static final UUID TENANT_B = UUID.fromString("22222222-2222-2222-2222-222222222222");

    protected int countStoresAs(UUID tenantId) {
        try (Connection connection = appConnection()) {
            setTenant(connection, tenantId);
            return queryInt(connection, "select count(*) from store");
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    protected int countStoresWithoutTenantSetting() {
        try (Connection connection = appConnection()) {
            return queryInt(connection, "select count(*) from store");
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    protected void insertStoreAs(UUID sessionTenant, UUID rowTenant, String code) {
        try (Connection connection = appConnection()) {
            setTenant(connection, sessionTenant);
            try (PreparedStatement statement = connection.prepareStatement("""
                    insert into store (id, tenant_id, code, name, region_code, region_name)
                    values (?, ?, ?, ?, ?, ?)
                    """)) {
                statement.setObject(1, UUID.randomUUID());
                statement.setObject(2, rowTenant);
                statement.setString(3, code);
                statement.setString(4, "越权门店");
                statement.setString(5, "EAST");
                statement.setString(6, "华东区");
                statement.executeUpdate();
            }
        } catch (SQLException e) {
            if ("42501".equals(e.getSQLState())) {
                throw new RlsViolation(e.getMessage());
            }
            throw new IllegalStateException(e);
        }
    }

    private static Connection appConnection() throws SQLException {
        DataSource dataSource = PostgresTestSupport.dataSource();
        return dataSource.getConnection();
    }

    private static void setTenant(Connection connection, UUID tenantId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("select set_config('app.tenant_id', ?, false)")) {
            statement.setString(1, tenantId.toString());
            statement.execute();
        }
    }

    private static int queryInt(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getInt(1);
        }
    }
}
