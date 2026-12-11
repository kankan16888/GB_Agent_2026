package com.cdagent.dictionary;

import com.cdagent.scope.ScopeViolationException;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DimensionResolverTest extends AbstractIntegrationTest {

    @Autowired
    private DimensionResolver resolver;

    @Test
    void resolvesStoreByCodeAndNameWithinScope() {
        assertEquals(List.of("S001"),
            resolver.resolveStore(AuthFixtures.TENANT_A, AuthFixtures.STORE_A, "S001"));
        assertEquals(List.of("S001"),
            resolver.resolveStore(AuthFixtures.TENANT_A, AuthFixtures.STORE_A, "上海一店"));
    }

    @Test
    void rejectsStoreOutsideScopeInsteadOfSilentlyFiltering() {
        assertThrows(ScopeViolationException.class,
            () -> resolver.resolveStore(AuthFixtures.TENANT_A, AuthFixtures.STORE_A, "S002"));
        assertThrows(ScopeViolationException.class,
            () -> resolver.resolveStore(AuthFixtures.TENANT_A, AuthFixtures.NOSCOPE_A, "S001"));
    }

    @Test
    void regionalManagerResolvesAllEastStores() {
        assertEquals(List.of("S001", "S002"),
            resolver.resolveStore(AuthFixtures.TENANT_A, AuthFixtures.REGION_A, "上海"));
    }

    @Test
    void resolvesCategoryWithAllDescendants() {
        assertEquals(List.of("C100", "C110", "C111"),
            resolver.resolveCategory(AuthFixtures.TENANT_A, AuthFixtures.MERCH_A, "女装"));
        assertEquals(List.of("C110"),
            resolver.resolveCategory(AuthFixtures.TENANT_A, AuthFixtures.SPECIALIST_A, "C110"));
    }

    @Test
    void rejectsCategoryOutsideScope() {
        assertThrows(ScopeViolationException.class,
            () -> resolver.resolveCategory(AuthFixtures.TENANT_A, AuthFixtures.MERCH_A, "男装"));
        assertThrows(ScopeViolationException.class,
            () -> resolver.resolveCategory(AuthFixtures.TENANT_A, AuthFixtures.SPECIALIST_A, "C111"));
    }

    @Test
    void emptyKeywordAndUnknownNameReturnEmpty() {
        assertTrue(resolver.resolveStore(AuthFixtures.TENANT_A, AuthFixtures.STORE_A, "  ").isEmpty());
        assertTrue(resolver.resolveStore(AuthFixtures.TENANT_A, AuthFixtures.STORE_A, "不存在").isEmpty());
        assertTrue(resolver.resolveCategory(AuthFixtures.TENANT_A, AuthFixtures.MERCH_A, "不存在").isEmpty());
    }

    @Test
    void productResolutionIsBlockedUntilProductMasterExists() {
        assertTrue(resolver.resolveProduct(AuthFixtures.TENANT_A, "款号A").isEmpty());
    }
}
