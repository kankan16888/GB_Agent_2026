package com.cdagent.config;

import java.util.ArrayList;
import java.util.List;

/**
 * 纯静态配置校验，便于单元测试；启动时存在违规即终止。
 */
public final class AppPropertiesValidator {

    private static final int MIN_SECRET_LENGTH = 32;

    private AppPropertiesValidator() {
    }

    public static List<String> validate(AppProperties props) {
        List<String> violations = new ArrayList<>();
        AppProperties.Db db = props.db();
        requireText(violations, "cdagent.db.url", db == null ? null : db.url());
        requireText(violations, "cdagent.db.username", db == null ? null : db.username());
        requireText(violations, "cdagent.db.password", db == null ? null : db.password());
        requireText(violations, "cdagent.db.migrator-username", db == null ? null : db.migratorUsername());
        requireText(violations, "cdagent.db.migrator-password", db == null ? null : db.migratorPassword());

        AppProperties.Session session = props.session();
        requireSecret(violations, "cdagent.session.secret", session == null ? null : session.secret());

        AppProperties.Scope scope = props.scope();
        requireSecret(violations, "cdagent.scope.signing-key", scope == null ? null : scope.signingKey());

        AppProperties.Audit audit = props.audit();
        requireSecret(violations, "cdagent.audit.signing-key", audit == null ? null : audit.signingKey());

        AppProperties.Erp erp = props.erp();
        requireSecret(violations, "cdagent.erp.secret-key", erp == null ? null : erp.secretKey());

        return violations;
    }

    private static void requireText(List<String> violations, String key, String value) {
        if (value == null || value.trim().isEmpty()) {
            violations.add(key + " is required");
        }
    }

    private static void requireSecret(List<String> violations, String key, String value) {
        if (value == null || value.trim().isEmpty()) {
            violations.add(key + " is required");
        } else if (value.length() < MIN_SECRET_LENGTH) {
            violations.add(key + " must be at least " + MIN_SECRET_LENGTH + " characters");
        }
    }
}
