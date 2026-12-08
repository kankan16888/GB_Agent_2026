package com.cdagent.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RolePermissionMatrixTest {

    @ParameterizedTest(name = "{0} + {1} -> {2}")
    @CsvSource({
        "STORE_MANAGER,        ARTIFACT_EXPORT,      true",
        "STORE_MANAGER,        COST_VIEW,            false",
        "STORE_MANAGER,        USER_MANAGE,          false",
        "REGIONAL_MANAGER,     ARTIFACT_VIEW_SCOPE,  true",
        "MERCHANDISE_MANAGER,  TEMPLATE_UPLOAD,      true",
        "MERCHANDISE_MANAGER,  COST_VIEW,            true",
        "MERCHANDISE_SPECIALIST, TEMPLATE_UPLOAD,    false",
        "MERCHANDISE_SPECIALIST, SHARE_ARTIFACT,     true",
        "TENANT_ADMIN,         AUDIT_VIEW,           true",
        "TENANT_ADMIN,         CONNECTION_MANAGE,    true"
    })
    void matchesSeedMatrix(RoleCode role, PermissionCode permission, boolean expected) {
        assertEquals(expected, SeedMatrix.roleHas(role, permission));
    }

    @Test
    void tenantAdminOwnsEveryPermission() {
        for (PermissionCode permission : PermissionCode.values()) {
            assertEquals(true, SeedMatrix.roleHas(RoleCode.TENANT_ADMIN, permission), permission.name());
        }
    }
}
