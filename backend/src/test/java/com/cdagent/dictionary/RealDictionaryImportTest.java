package com.cdagent.dictionary;

import com.cdagent.db.PostgresTestSupport;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import com.cdagent.tenant.TenantTransaction;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用客户真实字典做一次完整导入与核心表核对。
 * 只有设置 CDAGENT_DICTIONARY_FILE 时才运行；CI 没有该文件时跳过。
 */
class RealDictionaryImportTest extends AbstractIntegrationTest {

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
    void importsRealDictionaryAndVerifiesCoreTables() throws Exception {
        String file = System.getenv("CDAGENT_DICTIONARY_FILE");
        Assumptions.assumeTrue(file != null && !file.isBlank() && Files.exists(Path.of(file)),
            "CDAGENT_DICTIONARY_FILE is not set; real dictionary import skipped");

        DictionaryBundle bundle = DictionaryImportMain.readBundle(Path.of(file), "customer-2026.12.11");
        DictionaryVersion version = service.importVersion(
            AuthFixtures.TENANT_A, AuthFixtures.ADMIN_A, bundle);

        assertEquals(2105, version.tableCount(), "all index tables must be imported");
        assertEquals(61368, version.fieldCount(), "field count must match verified dictionary");
        assertEquals(5, version.failedTableCount(), "five detail pages are known to fail");

        assertField("C_STORE", "CODE");
        assertField("C_STORE", "NAME");
        assertField("M_PRODUCT", "NAME");
        assertField("M_SALE", "DOCNO");
        assertField("M_SALEITEM", "QTY");
        assertField("M_RETAIL", "DOCNO");
        assertField("M_RETAILITEM", "QTY");
        assertField("M_RETAILITEM", "PRICEACTUAL");
        assertField("M_RETAILITEM", "TOT_AMT_ACTUAL");
        assertField("C_STOCK_ITEM", "QTY");

        long fields = tenantTransaction.execute(AuthFixtures.TENANT_A,
            () -> jdbc.sql("select count(*) from field_dictionary where tenant_id = :tenant")
                .param("tenant", AuthFixtures.TENANT_A)
                .query(Long.class)
                .single());
        assertEquals(61368L, fields);

        System.out.printf("real dictionary verified: version=%s tables=%d fields=%d failed=%d%n",
            version.version(), version.tableCount(), version.fieldCount(), version.failedTableCount());
    }

    private void assertField(String tableCode, String fieldCode) {
        var field = service.requireField(AuthFixtures.TENANT_A, tableCode, fieldCode);
        assertTrue(field.description() != null && !field.description().isBlank(),
            tableCode + "." + fieldCode + " must keep its Chinese description");
    }
}
