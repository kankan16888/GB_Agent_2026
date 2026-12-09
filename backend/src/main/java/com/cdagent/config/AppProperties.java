package com.cdagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 应用配置，全部来自环境变量。运行账号与迁移账号严格分离。
 */
@ConfigurationProperties("cdagent")
public record AppProperties(Db db, Session session, Scope scope, Audit audit, Erp erp) {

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

    /**
     * ERP 连接配置：secret-key 用于 app_secret 的 AES-GCM 加密；
     * allowed-hosts 是 SSRF 白名单，空表示拒绝所有目标。
     */
    public record Erp(String secretKey, List<String> allowedHosts) {
        public Erp {
            allowedHosts = allowedHosts == null ? List.of() : allowedHosts.stream()
                .filter(host -> host != null && !host.isBlank())
                .map(String::trim)
                .toList();
        }
    }
}
