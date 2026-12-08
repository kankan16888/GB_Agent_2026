package com.cdagent.scope;

import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

abstract class ScopeTestSupport extends AbstractIntegrationTest {

    protected static final UUID TENANT_A = AuthFixtures.TENANT_A;
    protected static final UUID TENANT_B = AuthFixtures.TENANT_B;

    @Autowired
    protected ScopeService service;

    protected static UUID regionManagerId() {
        return AuthFixtures.REGION_A;
    }

    protected static UUID storeManagerId() {
        return AuthFixtures.STORE_A;
    }

    protected static UUID specialistId() {
        return AuthFixtures.SPECIALIST_A;
    }

    protected static UUID merchManagerId() {
        return AuthFixtures.MERCH_A;
    }

    protected static UUID userWithoutScopeId() {
        return AuthFixtures.NOSCOPE_A;
    }
}
