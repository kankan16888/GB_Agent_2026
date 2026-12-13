package com.cdagent.guard;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * 单实例护栏实现：按租户/用户信号量限并发，按行数与字节判定截断，按工具超时中断执行。
 * 多实例场景需要 Redis 等分布式配额，属 S5，不在本阶段实现。
 */
@Component
public class ConcurrencyLimiter implements QueryLimits, AutoCloseable {

    private final QueryGuardProperties properties;
    private final Map<UUID, Semaphore> tenantLimiters = new ConcurrentHashMap<>();
    private final Map<UUID, Semaphore> userLimiters = new ConcurrentHashMap<>();
    private final ExecutorService timeoutExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public ConcurrencyLimiter(QueryGuardProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Override
    public void acquire(UUID tenantId, UUID userId) {
        Semaphore tenant = tenantLimiters.computeIfAbsent(tenantId,
            key -> new Semaphore(properties.tenantConcurrency()));
        if (!tenant.tryAcquire()) {
            throw new LimitExceededException("租户并发超过上限 " + properties.tenantConcurrency());
        }
        Semaphore user = userLimiters.computeIfAbsent(userId,
            key -> new Semaphore(properties.userConcurrency()));
        if (!user.tryAcquire()) {
            tenant.release();
            throw new LimitExceededException("用户并发超过上限 " + properties.userConcurrency());
        }
    }

    @Override
    public void release(UUID tenantId, UUID userId) {
        Semaphore tenant = tenantLimiters.get(tenantId);
        if (tenant != null) {
            tenant.release();
        }
        Semaphore user = userLimiters.get(userId);
        if (user != null) {
            user.release();
        }
    }

    @Override
    public PartialResult evaluate(int rowsReturned, long bytes, boolean sourceTruncated,
                                  boolean sourcePartial, String sourceReason) {
        boolean rowExceeded = rowsReturned > properties.maxRows();
        boolean byteExceeded = bytes > properties.maxBytes();
        boolean truncated = sourceTruncated || rowExceeded || byteExceeded;
        String reason = "";
        if (rowExceeded) {
            reason = "row_limit_exceeded";
        } else if (byteExceeded) {
            reason = "byte_limit_exceeded";
        } else if (sourceTruncated) {
            reason = blank(sourceReason) ? "source_truncated" : sourceReason.trim();
        } else if (sourcePartial) {
            reason = sourceReason == null ? "" : sourceReason.trim();
        }
        int keptRows = rowExceeded ? properties.maxRows() : rowsReturned;
        return new PartialResult(truncated, sourcePartial, keptRows, bytes, reason);
    }

    @Override
    public <T> T runWithTimeout(Supplier<T> call) {
        Future<T> future = timeoutExecutor.submit(call::get);
        try {
            return future.get(properties.toolTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new ToolTimeoutException("工具执行超时（" + properties.toolTimeout() + "）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new ToolTimeoutException("工具执行被中断");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("工具执行失败", cause);
        }
    }

    @Override
    public int maxRows() {
        return properties.maxRows();
    }

    @Override
    public long maxBytes() {
        return properties.maxBytes();
    }

    @PreDestroy
    @Override
    public void close() {
        timeoutExecutor.shutdownNow();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
