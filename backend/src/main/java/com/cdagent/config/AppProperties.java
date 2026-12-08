package com.cdagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 应用配置，全部来自环境变量。运行账号与迁移账号严格分离。
 */
@ConfigurationProperties("cdagent")
public record AppProperties(Db db, Session session, Scope scope, Audit audit) {

    public record Db(
        String url,
        String username,
        String password,
        String migratorUsername,
        String migratorPassword
    ) {
    }

    public record Session(String secret) {
    }

    public record Scope(String signingKey) {
    }

    public record Audit(String signingKey) {
    }
}
