package com.cdagent.guard;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 单实例并发护栏：租户第 11 个、用户第 3 个并发被拒绝，释放后配额恢复。
 */
class ConcurrencyLimiterTest {

    private final UUID tenantId = UUID.randomUUID();
    private ConcurrencyLimiter limiter;

    @AfterEach
    void tearDown() {
        if (limiter != null) {
            limiter.close();
        }
    }

    @Test
    void eleventhTenantConcurrencyIsRejected() {
        limiter = limiter(10, 2);
        List<UUID> acquired = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            UUID userId = UUID.randomUUID();
            limiter.acquire(tenantId, userId);
            acquired.add(userId);
        }

        UUID extraUser = UUID.randomUUID();
        assertThrows(QueryLimits.LimitExceededException.class,
            () -> limiter.acquire(tenantId, extraUser));

        acquired.forEach(userId -> limiter.release(tenantId, userId));
    }

    @Test
    void thirdUserConcurrencyIsRejected() {
        limiter = limiter(10, 2);
        UUID userId = UUID.randomUUID();
        limiter.acquire(tenantId, userId);
        limiter.acquire(tenantId, userId);

        assertThrows(QueryLimits.LimitExceededException.class,
            () -> limiter.acquire(tenantId, userId));

        limiter.release(tenantId, userId);
        limiter.release(tenantId, userId);
    }

    @Test
    void releaseRestoresCapacity() {
        limiter = limiter(1, 1);
        UUID userId = UUID.randomUUID();
        limiter.acquire(tenantId, userId);
        limiter.release(tenantId, userId);
        assertDoesNotThrow(() -> {
            limiter.acquire(tenantId, userId);
            limiter.release(tenantId, userId);
        });
    }

    private ConcurrencyLimiter limiter(int tenantConcurrency, int userConcurrency) {
        return new ConcurrencyLimiter(new QueryGuardProperties(100, 1024, Duration.ofSeconds(1),
            Duration.ofMinutes(10), tenantConcurrency, userConcurrency, 100));
    }
}
