package com.cdagent.guard;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 查询限额：并发配额、行数/字节上限、工具超时与部分结果判定。
 * S2 为单实例内存实现；多实例分布式限流与异步执行在 S5 实现，本阶段不假装已支持。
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

    /**
     * 按阈值评估本次返回：超行数/字节记 truncated，来源部分失败记 partial。
     * sourcePartial=true 时 sourceReason 必填，否则抛 IllegalArgumentException。
     */
    PartialResult evaluate(int rowsReturned, long bytes, boolean sourceTruncated,
                           boolean sourcePartial, String sourceReason);

    /**
     * 在工具超时内执行；超时抛 {@link ToolTimeoutException}，标记可转异步（异步执行 S5）。
     */
    <T> T runWithTimeout(Supplier<T> call);

    int maxRows();

    long maxBytes();

    /**
     * 粗略估算返回载荷字节数，仅用于护栏判定，不作为精确计费口径。
     */
    static long estimateBytes(Object value) {
        if (value == null) {
            return 0;
        }
        if (value instanceof CharSequence text) {
            return text.toString().getBytes(StandardCharsets.UTF_8).length;
        }
        if (value instanceof Number || value instanceof Boolean) {
            return 8;
        }
        if (value instanceof Map<?, ?> map) {
            long bytes = 0;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                bytes += estimateBytes(entry.getKey()) + estimateBytes(entry.getValue());
            }
            return bytes;
        }
        if (value instanceof Collection<?> collection) {
            long bytes = 0;
            for (Object item : collection) {
                bytes += estimateBytes(item);
            }
            return bytes;
        }
        if (value instanceof Object[] array) {
            long bytes = 0;
            for (Object item : array) {
                bytes += estimateBytes(item);
            }
            return bytes;
        }
        return String.valueOf(value).getBytes(StandardCharsets.UTF_8).length;
    }

    class LimitExceededException extends RuntimeException {
        public LimitExceededException(String message) {
            super(message);
        }
    }

    class ToolTimeoutException extends RuntimeException {
        public ToolTimeoutException(String message) {
            super(message);
        }

        /**
         * 超时可转异步执行；S2 仅标记，异步任务中心在 S5 实现。
         */
        public boolean asyncEligible() {
            return true;
        }
    }
}
