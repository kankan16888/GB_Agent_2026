package com.cdagent.scope;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.TreeMap;

/**
 * 稳定 JSON 快照：键排序、集合排序，供签名与 S4 报表快照复用。
 */
public final class ScopeSnapshot {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ScopeSnapshot() {
    }

    public static String of(ScopeContext context) {
        Map<String, Object> payload = new TreeMap<>();
        payload.put("attributes", new TreeMap<>(context.attributes()));
        payload.put("categories", context.categories());
        payload.put("expiresAt", context.expiresAt().getEpochSecond());
        payload.put("issuedAt", context.issuedAt().getEpochSecond());
        payload.put("kid", context.kid());
        payload.put("stores", context.stores());
        payload.put("tenantId", context.tenantId().toString());
        payload.put("userId", context.userId().toString());
        try {
            return MAPPER.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize scope snapshot", e);
        }
    }
}
