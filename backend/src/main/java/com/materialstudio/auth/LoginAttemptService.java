package com.materialstudio.auth;

import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 轻量登录失败限流：同一用户名 60 秒内最多 5 次失败。
 * 单实例内存实现；多实例部署时需替换为 Redis 等集中存储。
 */
@Service
public class LoginAttemptService {
    private static final int MAX_FAILURES = 5;
    private static final long WINDOW_MILLIS = 60_000L;

    private final Clock clock;
    private final Map<String, Deque<Long>> failures = new ConcurrentHashMap<>();

    public LoginAttemptService() {
        this(Clock.systemUTC());
    }

    LoginAttemptService(Clock clock) {
        this.clock = clock;
    }

    public void checkAllowed(String username) {
        Deque<Long> q = failures.get(key(username));
        if (q == null) return;
        synchronized (q) {
            prune(q);
            if (q.size() >= MAX_FAILURES) {
                throw new BizException(ErrorCode.RATE_LIMITED, "登录尝试过于频繁，请稍后再试");
            }
        }
    }

    public void recordFailure(String username) {
        Deque<Long> q = failures.computeIfAbsent(key(username), k -> new ArrayDeque<>());
        synchronized (q) {
            prune(q);
            q.addLast(clock.millis());
        }
    }

    public void recordSuccess(String username) {
        failures.remove(key(username));
    }

    private void prune(Deque<Long> q) {
        long cutoff = clock.millis() - WINDOW_MILLIS;
        while (!q.isEmpty() && q.peekFirst() < cutoff) q.pollFirst();
    }

    private String key(String username) {
        return username == null ? "" : username.trim().toLowerCase();
    }
}
