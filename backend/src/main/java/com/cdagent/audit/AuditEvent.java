package com.cdagent.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 审计事件。规范化 payload 为键排序的稳定 JSON，时间统一为 UTC Instant 字符串。
 */
public record AuditEvent(
    Long auditId,
    UUID tenantId,
    UUID userId,
    String action,
    String objectType,
    String objectId,
    String result,
    String ip,
    String userAgent,
    String traceId,
    String detailJson,
    OffsetDateTime occurredAt,
    String prevHash,
    String payloadHash,
    String chainHash
) {

    private static final ObjectMapper MAPPER = new ObjectMapper()
        .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    public static String canonicalPayload(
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
        payload.put("detail", detail == null ? new TreeMap<>() : detail);
        payload.put("ip", ip);
        payload.put("objectId", objectId);
        payload.put("objectType", objectType);
        payload.put("occurredAt", occurredAt.toInstant().toString());
        payload.put("result", result);
        payload.put("tenantId", tenantId == null ? null : tenantId.toString());
        payload.put("traceId", traceId);
        payload.put("userAgent", userAgent);
        payload.put("userId", userId == null ? null : userId.toString());
        try {
            return MAPPER.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize audit payload", e);
        }
    }
}
