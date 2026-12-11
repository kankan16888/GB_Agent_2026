package com.cdagent.toolgateway;

import com.cdagent.scope.ScopeContext;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 工具调用上下文。S2-T3 先固化字段与构造边界，S2-T4 网关负责只从服务端会话构造。
 * 请求体中的 tenantId、stores、categories 等声明一律不得进入本对象。
 */
public record ToolContext(
    UUID tenantId,
    UUID userId,
    Set<String> roles,
    ScopeContext scope,
    String traceId
) {
    public ToolContext {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(userId, "userId");
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        traceId = traceId == null ? "" : traceId;
    }
}
