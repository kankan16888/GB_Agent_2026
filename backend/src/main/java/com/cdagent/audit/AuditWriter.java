package com.cdagent.audit;

import com.cdagent.tenant.TenantTransaction;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 审计追加的最小实现：写入事件并维护每租户哈希链。
 * T7 会补充只追加约束、链校验与查询接口。
 */
@Component
public class AuditWriter {

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;
    private final ObjectMapper objectMapper = new ObjectMapper();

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
        OffsetDateTime occurredAt = OffsetDateTime.now();
        String payload = canonicalPayload(tenantId, userId, action, objectType, objectId, result,
            ip, userAgent, traceId, detail, occurredAt);

        if (tenantId == null) {
            insertEvent(null, userId, action, objectType, objectId, result, ip, userAgent, traceId,
                detail, occurredAt, "GENESIS", payload);
            return;
        }

        tenantTransaction.execute(tenantId, () -> {
            jdbc.sql("""
                    insert into audit.audit_chain_head (tenant_id, last_audit_id, last_hash)
                    values (:tenant, null, 'GENESIS')
                    on conflict (tenant_id) do nothing
                    """)
                .param("tenant", tenantId)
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
                .param("hash", sha256(prevHash + "|" + payload))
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
        String chainHash = sha256(prevHash + "|" + payload);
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
            .param("payloadHash", sha256(payload))
            .param("chainHash", chainHash)
            .query(Long.class)
            .single();
    }

    private String canonicalPayload(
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
        OffsetDateTime occurredAt
    ) {
        Map<String, Object> payload = new TreeMap<>();
        payload.put("action", action);
        payload.put("detail", detail == null ? new TreeMap<>() : new TreeMap<>(detail));
        payload.put("ip", ip);
        payload.put("objectId", objectId);
        payload.put("objectType", objectType);
        payload.put("occurredAt", occurredAt.toString());
        payload.put("result", result);
        payload.put("tenantId", tenantId == null ? null : tenantId.toString());
        payload.put("traceId", traceId);
        payload.put("userAgent", userAgent);
        payload.put("userId", userId == null ? null : userId.toString());
        return detailJson(payload);
    }

    private String detailJson(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize audit payload", e);
        }
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
