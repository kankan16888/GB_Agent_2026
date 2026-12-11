package com.cdagent.dictionary;

import com.cdagent.db.PostgresTestSupport;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import com.cdagent.tenant.TenantTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DictionaryImportTest extends AbstractIntegrationTest {

    @Autowired
    private DictionaryService service;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TenantTransaction tenantTransaction;

    private final JdbcClient admin = JdbcClient.create(PostgresTestSupport.adminDataSource());

    @BeforeEach
    void cleanDictionary() {
        for (UUID tenant : List.of(AuthFixtures.TENANT_A, AuthFixtures.TENANT_B)) {
            admin.sql("delete from field_dictionary where tenant_id = :tenant").param("tenant", tenant).update();
            admin.sql("delete from table_dictionary where tenant_id = :tenant").param("tenant", tenant).update();
            admin.sql("delete from dictionary_version where tenant_id = :tenant").param("tenant", tenant).update();
        }
    }

    @Test
    void importsTrialDictionaryAndNormalizesFields() throws Exception {
        Path path = Path.of(getClass().getResource("/dictionary/trial-a.json").toURI());
        DictionaryBundle bundle = DictionaryImportMain.readBundle(path, "trial-a");

        DictionaryVersion version = service.importVersion(AuthFixtures.TENANT_A, AuthFixtures.ADMIN_A, bundle);

        assertEquals(4, version.tableCount());
        assertEquals(15, version.fieldCount());
        assertEquals(0, version.failedTableCount());
        assertEquals("trial-a", service.activeVersion(AuthFixtures.TENANT_A));

        List<FieldDictionary> retailFields = service.fields(AuthFixtures.TENANT_A, "m_retailitem");
        assertTrue(retailFields.stream().anyMatch(f -> f.fieldCode().equals("QTY")));
        assertTrue(retailFields.stream().anyMatch(f -> f.fieldCode().equals("TOT_AMT_ACTUAL")));

        FieldDictionary storeCode = service.requireField(AuthFixtures.TENANT_A, "c_store", "CODE");
        assertEquals("编号", storeCode.description());
        assertThrows(UnknownFieldException.class,
            () -> service.requireField(AuthFixtures.TENANT_A, "C_STORE", "NOT_A_FIELD"));
        assertThrows(UnknownTableException.class,
            () -> service.fields(AuthFixtures.TENANT_A, "NOT_A_TABLE"));

        FieldDictionary cost = service.requireField(AuthFixtures.TENANT_A, "M_PRODUCT", "COSTPRICE");
        assertTrue(cost.cost(), "COSTPRICE must be marked as cost");
        FieldDictionary password = service.requireField(AuthFixtures.TENANT_A, "C_STORE", "PASSWORD");
        assertTrue(password.sensitive(), "PASSWORD must be marked as sensitive");
    }

    @Test
    void newVersionDoesNotOverwriteOldVersion() {
        service.importVersion(AuthFixtures.TENANT_A, bundle("v1", List.of(
            field("QTY", "数量"))));
        service.importVersion(AuthFixtures.TENANT_A, bundle("v2", List.of(
            field("QTY", "数量"), field("TOT_AMT_ACTUAL", "实际金额"))));

        assertEquals(1, service.fields(AuthFixtures.TENANT_A, "v1", "M_RETAILITEM").size());
        assertEquals(2, service.fields(AuthFixtures.TENANT_A, "v2", "M_RETAILITEM").size());
        assertEquals(2, service.fields(AuthFixtures.TENANT_A, "M_RETAILITEM").size());
    }

    @Test
    void activateRollsBackToPreviousVersion() {
        service.importVersion(AuthFixtures.TENANT_A, bundle("v1", List.of(field("QTY", "数量"))));
        service.importVersion(AuthFixtures.TENANT_A, bundle("v2", List.of(
            field("QTY", "数量"), field("TOT_AMT_ACTUAL", "实际金额"))));

        service.activate(AuthFixtures.TENANT_A, AuthFixtures.ADMIN_A, "v1");

        assertEquals("v1", service.activeVersion(AuthFixtures.TENANT_A));
        assertEquals(1, service.fields(AuthFixtures.TENANT_A, "M_RETAILITEM").size());
        assertThrows(UnknownDictionaryVersionException.class,
            () -> service.activate(AuthFixtures.TENANT_A, "missing"));
    }

    @Test
    void dictionaryIsIsolatedByTenant() {
        service.importVersion(AuthFixtures.TENANT_A, bundle("v1", List.of(field("QTY", "数量"))));

        assertThrows(UnknownDictionaryVersionException.class,
            () -> service.fields(AuthFixtures.TENANT_B, "M_RETAILITEM"));

        long tables = tenantTransaction.execute(AuthFixtures.TENANT_B,
            () -> jdbc.sql("select count(*) from table_dictionary").query(Long.class).single());
        long versions = tenantTransaction.execute(AuthFixtures.TENANT_B,
            () -> jdbc.sql("select count(*) from dictionary_version").query(Long.class).single());
        assertEquals(0, tables);
        assertEquals(0, versions);
    }

    @Test
    void appCannotUpdateOrDeleteDictionaryHistory() {
        service.importVersion(AuthFixtures.TENANT_A, bundle("v1", List.of(field("QTY", "数量"))));

        assertThrows(DataAccessException.class, () -> tenantTransaction.execute(AuthFixtures.TENANT_A,
            () -> jdbc.sql("update table_dictionary set table_name = 'changed'").update()));
        assertThrows(DataAccessException.class, () -> tenantTransaction.execute(AuthFixtures.TENANT_A,
            () -> jdbc.sql("delete from field_dictionary").update()));
    }

    @Test
    void importAndActivateWriteAuditEvents() {
        service.importVersion(AuthFixtures.TENANT_A, AuthFixtures.ADMIN_A,
            bundle("audit-v1", List.of(field("QTY", "数量"))));
        service.activate(AuthFixtures.TENANT_A, AuthFixtures.ADMIN_A, "audit-v1");

        Long events = admin.sql("""
                select count(*) from audit.audit_events
                where tenant_id = :tenant
                  and ((action = 'dictionary.imported' and detail ->> 'version' = 'audit-v1')
                    or (action = 'dictionary.activated' and detail ->> 'to' = 'audit-v1'))
                """)
            .param("tenant", AuthFixtures.TENANT_A)
            .query(Long.class)
            .single();
        assertEquals(2, events);
    }

    private static DictionaryBundle bundle(String version, List<DictionaryBundle.FieldEntry> fields) {
        return new DictionaryBundle(version, "test", List.of(new DictionaryBundle.TableEntry(
            90003, "M_RETAILITEM", "零售明细", "零售中心", "零售管理",
            "表：M_RETAILITEM", "ok", null, fields)));
    }

    private static DictionaryBundle.FieldEntry field(String code, String description) {
        return new DictionaryBundle.FieldEntry("检索用字段", code, description,
            "字符串,长度:80", "", "", "", false, false);
    }
}
