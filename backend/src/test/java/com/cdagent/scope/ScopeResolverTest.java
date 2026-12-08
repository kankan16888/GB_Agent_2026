package com.cdagent.scope;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScopeResolverTest extends ScopeTestSupport {

    @Test
    void expandsRegionStoresAndCategorySubtree() {
        var ctx = service.resolve(TENANT_A, regionManagerId());

        assertEquals(List.of("S001", "S002", "S003"), ctx.stores());
        assertEquals(List.of("C100", "C110", "C111"),
            service.resolve(TENANT_A, merchManagerId()).categories());
    }

    @Test
    void storeManagerAndSpecialistScopes() {
        var storeManager = service.resolve(TENANT_A, storeManagerId());
        assertEquals(List.of("S001"), storeManager.stores());
        assertEquals(List.of(), storeManager.categories());

        var specialist = service.resolve(TENANT_A, specialistId());
        assertEquals(List.of("S001"), specialist.stores());
        assertEquals(List.of("C110"), specialist.categories());
    }

    @Test
    void emptyScopeMeansNoDataNotEverything() {
        var ctx = service.resolve(TENANT_A, userWithoutScopeId());
        assertEquals(List.of(), ctx.stores());
        assertEquals(List.of(), ctx.categories());
    }

    @Test
    void tenantIsolationAtResolverLevel() {
        var ctx = service.resolve(TENANT_B, com.cdagent.testsupport.AuthFixtures.STORE_B);
        assertEquals(List.of("S101"), ctx.stores());
        assertEquals(List.of(), ctx.categories());
    }
}
