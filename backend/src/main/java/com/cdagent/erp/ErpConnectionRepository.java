package com.cdagent.erp;

import com.cdagent.tenant.TenantContext;
import com.cdagent.tenant.TenantTransaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * erp_connection 仓储：所有读写经 TenantTransaction；返回对象永不包含密文。
 * 密文仅供服务端运行期解密，单独以 internal 方法读取。
 */
@Component
public class ErpConnectionRepository {

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;

    public ErpConnectionRepository(JdbcClient jdbc, TenantTransaction tenantTransaction) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
    }

    public Optional<ErpConnectionView> find() {
        UUID tenantId = TenantContext.requireTenantId();
        return tenantTransaction.execute(tenantId, () -> jdbc.sql("""
                select id, name, base_url, appkey, envelope, client_id, org_id, page_size,
                       timeout_ms, rate_limit_per_minute, table_dict_version, status,
                       last_check_at, secret_updated_at
                from erp_connection
                where tenant_id = :tenant
                order by created_at
                limit 1
                """)
            .param("tenant", tenantId)
            .query((rs, rowNum) -> new ErpConnectionView(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString("base_url"),
                rs.getString("appkey"),
                rs.getString("envelope"),
                rs.getString("client_id"),
                rs.getString("org_id"),
                rs.getInt("page_size"),
                rs.getInt("timeout_ms"),
                rs.getInt("rate_limit_per_minute"),
                rs.getString("table_dict_version"),
                rs.getString("status"),
                rs.getObject("last_check_at", OffsetDateTime.class),
                rs.getObject("secret_updated_at", OffsetDateTime.class)))
            .optional());
    }

    /**
     * 仅限服务端运行期解密使用；不得把返回值传给前端或写入日志。
     */
    public Optional<byte[]> findSecretCiphertext() {
        UUID tenantId = TenantContext.requireTenantId();
        return tenantTransaction.execute(tenantId, () -> jdbc.sql("""
                select secret_ciphertext from erp_connection
                where tenant_id = :tenant
                order by created_at
                limit 1
                """)
            .param("tenant", tenantId)
            .query((rs, rowNum) -> rs.getBytes("secret_ciphertext"))
            .optional());
    }

    public void save(ErpConnectionInput input) {
        Objects.requireNonNull(input, "input");
        UUID tenantId = TenantContext.requireTenantId();
        tenantTransaction.execute(tenantId, () -> {
            int updated = jdbc.sql("""
                    update erp_connection
                    set name = :name,
                        base_url = :baseUrl,
                        appkey = :appkey,
                        secret_ciphertext = :secret,
                        envelope = :envelope,
                        client_id = :clientId,
                        org_id = :orgId,
                        page_size = :pageSize,
                        timeout_ms = :timeoutMs,
                        rate_limit_per_minute = :rateLimit,
                        table_dict_version = :tableDictVersion,
                        secret_updated_at = now()
                    where tenant_id = :tenant
                    """)
                .param("name", input.name())
                .param("baseUrl", input.baseUrl())
                .param("appkey", input.appkey())
                .param("secret", input.secretCiphertext())
                .param("envelope", input.envelope())
                .param("clientId", input.clientId())
                .param("orgId", input.orgId())
                .param("pageSize", input.pageSize())
                .param("timeoutMs", input.timeoutMs())
                .param("rateLimit", input.rateLimitPerMinute())
                .param("tableDictVersion", input.tableDictVersion())
                .param("tenant", tenantId)
                .update();
            if (updated == 0) {
                jdbc.sql("""
                        insert into erp_connection
                          (id, tenant_id, name, base_url, appkey, secret_ciphertext, envelope,
                           client_id, org_id, page_size, timeout_ms, rate_limit_per_minute,
                           table_dict_version, status, secret_updated_at)
                        values
                          (:id, :tenant, :name, :baseUrl, :appkey, :secret, :envelope,
                           :clientId, :orgId, :pageSize, :timeoutMs, :rateLimit,
                           :tableDictVersion, :status, now())
                        """)
                    .param("id", UUID.randomUUID())
                    .param("tenant", tenantId)
                    .param("name", input.name())
                    .param("baseUrl", input.baseUrl())
                    .param("appkey", input.appkey())
                    .param("secret", input.secretCiphertext())
                    .param("envelope", input.envelope())
                    .param("clientId", input.clientId())
                    .param("orgId", input.orgId())
                    .param("pageSize", input.pageSize())
                    .param("timeoutMs", input.timeoutMs())
                    .param("rateLimit", input.rateLimitPerMinute())
                    .param("tableDictVersion", input.tableDictVersion())
                    .param("status", input.status() == null ? "unconfigured" : input.status())
                    .update();
            }
            return null;
        });
    }

    public record ErpConnectionView(
        UUID id,
        String name,
        String baseUrl,
        String appkey,
        String envelope,
        String clientId,
        String orgId,
        int pageSize,
        int timeoutMs,
        int rateLimitPerMinute,
        String tableDictVersion,
        String status,
        OffsetDateTime lastCheckAt,
        OffsetDateTime secretUpdatedAt
    ) {
    }

    public record ErpConnectionInput(
        String name,
        String baseUrl,
        String appkey,
        byte[] secretCiphertext,
        String envelope,
        String clientId,
        String orgId,
        int pageSize,
        int timeoutMs,
        int rateLimitPerMinute,
        String tableDictVersion,
        String status
    ) {
    }
}
