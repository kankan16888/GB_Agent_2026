// spike/src/test/java/com/cdagent/spike/security/RlsProbeTest.java
package com.cdagent.spike.security;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Testcontainers
class RlsProbeTest {

    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("probe").withUsername("postgres").withPassword("postgres");

    @Test
    void appRoleOnlySeesItsTenantRows() throws Exception {
        try (var admin = DriverManager.getConnection(pg.getJdbcUrl(), "postgres", "postgres")) {
            var st = admin.createStatement();
            st.execute("create role app_user login password 'app' nosuperuser nobypassrls");
            st.execute("""
                create table probe_user(
                  id uuid primary key,
                  tenant_id uuid not null,
                  name text not null
                )
                """);
            st.execute("alter table probe_user enable row level security");
            st.execute("alter table probe_user force row level security");
            st.execute("""
                create policy tenant_isolation on probe_user
                using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
                """);
            st.execute("grant select on probe_user to app_user");
            st.execute("""
                insert into probe_user values
                ('00000000-0000-0000-0000-000000000001','11111111-1111-1111-1111-111111111111','A'),
                ('00000000-0000-0000-0000-000000000002','22222222-2222-2222-2222-222222222222','B')
                """);
        }

        try (var app = DriverManager.getConnection(pg.getJdbcUrl(), "app_user", "app")) {
            var st = app.createStatement();
            st.execute("set app.tenant_id = '11111111-1111-1111-1111-111111111111'");
            var rs = st.executeQuery("select name from probe_user");
            List<String> names = new ArrayList<>();
            while (rs.next()) {
                names.add(rs.getString(1));
            }
            assertEquals(List.of("A"), names);
        }

        try (var app = DriverManager.getConnection(pg.getJdbcUrl(), "app_user", "app")) {
            var st = app.createStatement();
            var rs = st.executeQuery("select count(*) from probe_user");
            rs.next();
            assertEquals(0, rs.getInt(1), "未设置 app.tenant_id 时必须返回空，而不是全量");
        }
    }
}
