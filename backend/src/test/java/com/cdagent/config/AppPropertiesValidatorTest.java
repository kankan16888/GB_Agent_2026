package com.cdagent.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AppPropertiesValidatorTest {

    @Test
    void reportsEveryMissingRequiredValue() {
        var props = new AppProperties(
            new AppProperties.Db(null, null, null, null, null),
            new AppProperties.Session(null),
            new AppProperties.Scope(null),
            new AppProperties.Audit(null),
            new AppProperties.Erp(null, List.of())
        );

        List<String> violations = AppPropertiesValidator.validate(props);

        assertTrue(violations.contains("cdagent.db.url is required"));
        assertTrue(violations.contains("cdagent.db.username is required"));
        assertTrue(violations.contains("cdagent.db.password is required"));
        assertTrue(violations.contains("cdagent.db.migrator-username is required"));
        assertTrue(violations.contains("cdagent.db.migrator-password is required"));
        assertTrue(violations.contains("cdagent.session.secret is required"));
        assertTrue(violations.contains("cdagent.scope.signing-key is required"));
        assertTrue(violations.contains("cdagent.audit.signing-key is required"));
        assertTrue(violations.contains("cdagent.erp.secret-key is required"));
    }

    @Test
    void rejectsShortSecrets() {
        var props = new AppProperties(
            new AppProperties.Db("jdbc:postgresql://localhost:5432/cdagent", "cdagent_app", "pwd", "cdagent_migrator", "pwd"),
            new AppProperties.Session("short"),
            new AppProperties.Scope("short"),
            new AppProperties.Audit("short"),
            new AppProperties.Erp("short", List.of())
        );

        List<String> violations = AppPropertiesValidator.validate(props);

        assertTrue(violations.contains("cdagent.session.secret must be at least 32 characters"));
        assertTrue(violations.contains("cdagent.scope.signing-key must be at least 32 characters"));
        assertTrue(violations.contains("cdagent.audit.signing-key must be at least 32 characters"));
        assertTrue(violations.contains("cdagent.erp.secret-key must be at least 32 characters"));
    }
}
