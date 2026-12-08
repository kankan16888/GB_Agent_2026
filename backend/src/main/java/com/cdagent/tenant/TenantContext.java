package com.cdagent.tenant;

import java.util.Optional;
import java.util.UUID;

/**
 * 请求级租户上下文。只允许从服务端会话写入，绝不读取请求头或请求参数中的租户声明。
 */
public final class TenantContext {

    public static final String TENANT_ID = "cdagent.tenant_id";
    public static final String USER_ID = "cdagent.user_id";

    private static final ThreadLocal<Identity> HOLDER = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(UUID tenantId, UUID userId) {
        HOLDER.set(new Identity(tenantId, userId));
    }

    public static Optional<UUID> currentTenantId() {
        Identity identity = HOLDER.get();
        return identity == null ? Optional.empty() : Optional.of(identity.tenantId());
    }

    public static Optional<UUID> currentUserId() {
        Identity identity = HOLDER.get();
        return identity == null ? Optional.empty() : Optional.of(identity.userId());
    }

    public static UUID requireTenantId() {
        return currentTenantId().orElseThrow(() -> new IllegalStateException("No tenant in session context"));
    }

    public static UUID requireUserId() {
        return currentUserId().orElseThrow(() -> new IllegalStateException("No user in session context"));
    }

    public static void clear() {
        HOLDER.remove();
    }

    private record Identity(UUID tenantId, UUID userId) {
    }
}
