package com.cdagent.db;

import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;

/**
 * 集成测试数据库支撑：优先使用环境变量指向的原生 PostgreSQL 16（Docker 缺失时的替代），
 * 否则回退到 Testcontainers。两者都是真实 PostgreSQL，不使用 H2。
 *
 * <p>原生模式所需环境变量：CDAGENT_TEST_PG_SUPERUSER_PASSWORD、CDAGENT_TEST_PG_MIGRATOR_PASSWORD、
 * CDAGENT_TEST_PG_APP_PASSWORD；可选 CDAGENT_TEST_PG_HOST（默认 localhost）、
 * CDAGENT_TEST_PG_PORT（默认 55432）、CDAGENT_TEST_PG_SUPERUSER（默认 postgres）、
 * CDAGENT_TEST_PG_MAINTENANCE_DB（默认 postgres）。</p>
 */
public final class PostgresTestSupport {

    private static final String MIGRATOR_USER = "cdagent_migrator";
    private static final String APP_USER = "cdagent_app";

    private static DataSource dataSource;
    private static DataSource migratorDataSource;
    private static DataSource adminDataSource;

    private PostgresTestSupport() {
    }

    public static synchronized DataSource dataSource() {
        if (dataSource == null) {
            dataSource = start();
        }
        return dataSource;
    }

    public static synchronized DataSource migratorDataSource() {
        dataSource();
        return migratorDataSource;
    }

    public static synchronized DataSource adminDataSource() {
        dataSource();
        return adminDataSource;
    }

    private static DataSource start() {
        String superPassword = System.getenv("CDAGENT_TEST_PG_SUPERUSER_PASSWORD");
        if (superPassword != null && !superPassword.isBlank()) {
            return startExternal(superPassword);
        }
        return startWithTestcontainers();
    }

    private static DataSource startExternal(String superPassword) {
        String host = env("CDAGENT_TEST_PG_HOST", "localhost");
        int port = Integer.parseInt(env("CDAGENT_TEST_PG_PORT", "55432"));
        String superUser = env("CDAGENT_TEST_PG_SUPERUSER", "postgres");
        String maintenanceDb = env("CDAGENT_TEST_PG_MAINTENANCE_DB", "postgres");
        String migratorPassword = requireEnv("CDAGENT_TEST_PG_MIGRATOR_PASSWORD");
        String appPassword = requireEnv("CDAGENT_TEST_PG_APP_PASSWORD");

        String adminUrl = "jdbc:postgresql://" + host + ":" + port + "/" + maintenanceDb;
        String dbName = "cdagent_test_" + randomSuffix();

        try (Connection connection = DriverManager.getConnection(adminUrl, superUser, superPassword);
             Statement statement = connection.createStatement()) {
            statement.execute(createRolesSql(migratorPassword, appPassword));
            statement.execute("create database " + dbName + " owner " + MIGRATOR_USER);
            statement.execute("grant connect on database " + dbName + " to " + APP_USER);
        } catch (Exception e) {
            throw new IllegalStateException("无法通过原生 PostgreSQL 准备测试库，检查 CDAGENT_TEST_PG_* 环境变量", e);
        }

        Runtime.getRuntime().addShutdownHook(new Thread(() -> dropDatabase(adminUrl, superUser, superPassword, dbName)));

        String dbUrl = "jdbc:postgresql://" + host + ":" + port + "/" + dbName;
        migratorDataSource = new DriverManagerDataSource(dbUrl, MIGRATOR_USER, migratorPassword);
        adminDataSource = new DriverManagerDataSource(dbUrl, superUser, superPassword);
        migrate(dbUrl, migratorPassword);
        return new DriverManagerDataSource(dbUrl, APP_USER, appPassword);
    }

    private static DataSource startWithTestcontainers() {
        PostgreSQLContainer<?> container = new PostgreSQLContainer<>("postgres:16");
        container.start();
        Runtime.getRuntime().addShutdownHook(new Thread(container::stop));

        String adminUrl = container.getJdbcUrl();
        String databaseBaseUrl = adminUrl.substring(0, adminUrl.lastIndexOf('/'));
        String dbName = "cdagent";
        String dbUrl = databaseBaseUrl + "/" + dbName;
        String migratorPassword = randomSuffix();
        String appPassword = randomSuffix();

        try (Connection connection = DriverManager.getConnection(adminUrl, container.getUsername(), container.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute(createRolesSql(migratorPassword, appPassword));
            statement.execute("create database " + dbName + " owner " + MIGRATOR_USER);
            statement.execute("grant connect on database " + dbName + " to " + APP_USER);
        } catch (Exception e) {
            throw new IllegalStateException("无法准备 Testcontainers 测试库", e);
        }

        migrate(dbUrl, migratorPassword);
        migratorDataSource = new DriverManagerDataSource(dbUrl, MIGRATOR_USER, migratorPassword);
        adminDataSource = new DriverManagerDataSource(dbUrl, container.getUsername(), container.getPassword());
        return new DriverManagerDataSource(dbUrl, APP_USER, appPassword);
    }

    private static void migrate(String url, String migratorPassword) {
        Flyway.configure()
            .dataSource(url, MIGRATOR_USER, migratorPassword)
            .schemas("public", "audit")
            .load()
            .migrate();
    }

    private static String createRolesSql(String migratorPassword, String appPassword) {
        return """
            do $$
            begin
              if not exists (select 1 from pg_roles where rolname = '%s') then
                create role %s login password '%s' nosuperuser nobypassrls;
              end if;
              if not exists (select 1 from pg_roles where rolname = '%s') then
                create role %s login password '%s' nosuperuser nobypassrls;
              end if;
            end $$;
            """.formatted(
            MIGRATOR_USER, MIGRATOR_USER, escape(migratorPassword),
            APP_USER, APP_USER, escape(appPassword));
    }

    private static void dropDatabase(String adminUrl, String superUser, String superPassword, String dbName) {
        try (Connection connection = DriverManager.getConnection(adminUrl, superUser, superPassword);
             Statement statement = connection.createStatement()) {
            statement.execute("select pg_terminate_backend(pid) from pg_stat_activity "
                + "where datname = '" + dbName + "' and pid <> pg_backend_pid()");
            statement.execute("drop database if exists " + dbName);
        } catch (Exception ignored) {
            // 清理失败不影响测试结论，仅遗留一个临时库。
        }
    }

    private static String env(String key, String defaultValue) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private static String requireEnv(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(key + " is required to run integration tests against native PostgreSQL");
        }
        return value;
    }

    private static String randomSuffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private static String escape(String value) {
        return value.replace("'", "''");
    }
}
