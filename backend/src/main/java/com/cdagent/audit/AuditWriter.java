package com.cdagent.audit;

import com.cdagent.tenant.TenantTransaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 审计追加：同一事务内锁定链头、插入事件并推进哈希链。
 * T7 起由 V4 触发器保证事件只追加。
 */
@Component
public class AuditWriter {

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;

    public AuditWriter(JdbcClient jdbc, TenantTransaction tenantTransaction) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
    }

    public void append(
        UUID tenantId,
        UUID userId,
        String action,
        String objectType,
        String objectId,
        String result,
        String ip,
        String userAgent,
        String traceId,
        Map<String, Object> detail
    ) {
        OffsetDateTime occurredAt = OffsetDateTime.now().truncatedTo(ChronoUnit.MICROS);
        String payload = AuditEvent.canonicalPayload(tenantId, userId, action, objectType, objectId, result,
            ip, userAgent, traceId, detail, occurredAt);

        if (tenantId == null) {
            insertEvent(null, userId, action, objectType, objectId, result, ip, userAgent, traceId,
                detail, occurredAt, AuditChain.GENESIS, payload);
            return;
        }

        tenantTransaction.execute(tenantId, () -> {
            jdbc.sql("""
                    insert into audit.audit_chain_head (tenant_id, last_audit_id, last_hash)
                    values (:tenant, null, :genesis)
                    on conflict (tenant_id) do nothing
                    """)
                .param("tenant", tenantId)
                .param("genesis", AuditChain.GENESIS)
                .update();

            String prevHash = jdbc.sql("select last_hash from audit.audit_chain_head where tenant_id = :tenant for update")
                .param("tenant", tenantId)
                .query(String.class)
                .single();

            long auditId = insertEvent(tenantId, userId, action, objectType, objectId, result, ip, userAgent,
                traceId, detail, occurredAt, prevHash, payload);

            jdbc.sql("""
                    update audit.audit_chain_head
                    set last_audit_id = :auditId, last_hash = :hash, updated_at = now()
                    where tenant_id = :tenant
                    """)
                .param("auditId", auditId)
                .param("hash", AuditChain.next(prevHash, payload))
                .param("tenant", tenantId)
                .update();
            return null;
        });
    }

    private long insertEvent(
        UUID tenantId,
        UUID userId,
        String action,
        String objectType,
        String objectId,
        String result,
        String ip,
        String userAgent,
        String traceId,
        Map<String, Object> detail,
        OffsetDateTime occurredAt,
        String prevHash,
        String payload
    ) {
        String payloadHash = AuditChain.sha256Hex(payload);
        String chainHash = AuditChain.next(prevHash, payload);
        return jdbc.sql("""
                insert into audit.audit_events
                  (tenant_id, user_id, action, object_type, object_id, result, ip, user_agent,
                   trace_id, detail, occurred_at, prev_hash, payload_hash, chain_hash)
                values
                  (:tenant, :user, :action, :objectType, :objectId, :result, :ip, :userAgent,
                   :traceId, cast(:detail as jsonb), :occurredAt, :prevHash, :payloadHash, :chainHash)
                returning audit_id
                """)
            .param("tenant", tenantId)
            .param("user", userId)
            .param("action", action)
            .param("objectType", objectType)
            .param("objectId", objectId)
            .param("result", result)
            .param("ip", ip)
            .param("userAgent", userAgent)
            .param("traceId", traceId)
            .param("detail", detailJson(detail))
            .param("occurredAt", occurredAt)
            .param("prevHash", prevHash)
            .param("payloadHash", payloadHash)
            .param("chainHash", chainHash)
            .query(Long.class)
            .single();
    }

    private static String detailJson(Map<String, Object> detail) {
        try {
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .configure(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
            return mapper.writeValueAsString(detail == null ? new TreeMap<>() : detail);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize audit detail", e);
        }
    }
}
