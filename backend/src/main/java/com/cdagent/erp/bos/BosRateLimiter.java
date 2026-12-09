package com.cdagent.erp.bos;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 单连接本地限流：60 秒滑动窗口内超过每分钟上限即拒绝，等待由调用方决定。
 * 多实例分布式限流不在此实现。
 */
public final class BosRateLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final int limitPerMinute;
    private final Deque<Instant> recent = new ArrayDeque<>();

    public BosRateLimiter(int limitPerMinute) {
        if (limitPerMinute <= 0) {
            throw new IllegalArgumentException("rate limit must be positive");
        }
        this.limitPerMinute = limitPerMinute;
    }

    public synchronized void acquire() {
        Instant now = Instant.now();
        Instant threshold = now.minus(WINDOW);
        while (!recent.isEmpty() && !recent.peekFirst().isAfter(threshold)) {
            recent.pollFirst();
        }
        if (recent.size() >= limitPerMinute) {
            throw new BosConnector.BosRateLimitedException("Bos 请求超过本地限流阈值");
        }
        recent.addLast(now);
    }
}
