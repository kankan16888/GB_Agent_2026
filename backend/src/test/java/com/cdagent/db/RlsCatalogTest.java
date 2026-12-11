package com.cdagent.db;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RlsCatalogTest {

    private static final List<String> RLS_TABLES = List.of(
        "public.app_user",
        "public.app_role",
        "public.role_permission",
        "public.user_role",
        "public.store",
        "public.category",
        "public.user_store_scope",
        "public.user_region_scope",
        "public.user_category_scope",
        "public.erp_connection",
        "public.dictionary_version",
        "public.table_dictionary",
        "public.field_dictionary",
        "public.metric_definition",
        "audit.audit_events"
    );

    @Test
    void everyBusinessTableEnablesAndForcesRls() {
        JdbcClient admin = JdbcClient.create(PostgresTestSupport.adminDataSource());

        for (String table : RLS_TABLES) {
            Map<String, Boolean> flags = admin.sql("""
                    select relrowsecurity, relforcerowsecurity
                    from pg_class where oid = cast(:table as regclass)
                    """)
                .param("table", table)
                .query((rs, rowNum) -> Map.of(
                    "enabled", rs.getBoolean("relrowsecurity"),
                    "forced", rs.getBoolean("relforcerowsecurity")))
                .single();
            assertTrue(flags.get("enabled"), table + " must enable RLS");
            assertTrue(flags.get("forced"), table + " must force RLS");
        }
    }

    @Test
    void appRoleCannotBypassRls() {
        JdbcClient admin = JdbcClient.create(PostgresTestSupport.adminDataSource());

        Map<String, Boolean> role = admin.sql(
                "select rolsuper, rolbypassrls from pg_roles where rolname = 'cdagent_app'")
            .query((rs, rowNum) -> Map.of(
                "superuser", rs.getBoolean("rolsuper"),
                "bypassrls", rs.getBoolean("rolbypassrls")))
            .single();

        assertFalse(role.get("superuser"), "cdagent_app must not be superuser");
        assertFalse(role.get("bypassrls"), "cdagent_app must not bypass RLS");
    }
}
