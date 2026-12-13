package com.cdagent.db;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchemaSmokeTest {

    @Test
    void migrationsCreateEveryS1Table() {
        var jdbc = JdbcClient.create(PostgresTestSupport.dataSource());

        List<String> tables = jdbc.sql("""
                select table_schema || '.' || table_name
                from information_schema.tables
                where table_schema in ('public', 'audit')
                """).query(String.class).list();

        assertTrue(tables.contains("public.tenant"));
        assertTrue(tables.contains("public.app_user"));
        assertTrue(tables.contains("public.app_role"));
        assertTrue(tables.contains("public.user_store_scope"));
        assertTrue(tables.contains("public.user_category_scope"));
        assertTrue(tables.contains("audit.audit_events"));
        assertTrue(tables.contains("audit.audit_chain_head"));
    }

    @Test
    void seedsTwoTenantsAndFixedReferenceData() {
        var jdbc = JdbcClient.create(PostgresTestSupport.adminDataSource());

        assertTrue(jdbc.sql("select count(*) from tenant").query(Integer.class).single() >= 2,
            "seed tenants must exist; other test classes may add tenants to the shared schema");
        assertEquals(5, jdbc.sql("select count(*) from app_role where tenant_id = '11111111-1111-1111-1111-111111111111'::uuid")
                .query(Integer.class).single());
        assertEquals(3, jdbc.sql("select count(*) from store where tenant_id = '11111111-1111-1111-1111-111111111111'::uuid")
                .query(Integer.class).single());
    }
}
