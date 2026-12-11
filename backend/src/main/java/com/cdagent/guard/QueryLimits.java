package com.cdagent.guard;

import java.util.UUID;

/**
 * 查询限额扩展点。S2-T4 只接入接口，具体行数/字节/并发实现与压测由 S2-T8 完成。
 * 未注册实现时网关不施加限额，该缺口在 T8 补齐前必须在证据中如实标注。
 */
public interface QueryLimits {

    /**
     * 执行前登记一次工具调用；超限抛出 {@link LimitExceededException}。
     */
    void acquire(UUID tenantId, UUID userId);

    /**
     * 执行结束后释放并发配额；必须与 acquire 成对调用。
     */
    void release(UUID tenantId, UUID userId);

    class LimitExceededException extends RuntimeException {
        public LimitExceededException(String message) {
            super(message);
        }
    }
}
