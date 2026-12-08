package com.cdagent.db;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TenantIsolationTest extends RlsTestSupport {

    @Test
    void tenantSeesOnlyItsOwnRows() {
        assertEquals(3, countStoresAs(TENANT_A)); // S001,S002,S003
        assertEquals(1, countStoresAs(TENANT_B)); // S101
    }

    @Test
    void missingTenantSettingReturnsNoRows() {
        assertEquals(0, countStoresWithoutTenantSetting());
    }

    @Test
    void cannotInsertRowForAnotherTenant() {
        assertThrows(RlsViolation.class, () -> insertStoreAs(TENANT_A, TENANT_B, "S999"));
    }
}
