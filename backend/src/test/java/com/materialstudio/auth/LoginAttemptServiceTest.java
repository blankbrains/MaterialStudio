package com.materialstudio.auth;

import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LoginAttemptServiceTest {

    static class MutableClock extends Clock {
        final AtomicLong millis = new AtomicLong(1_000_000L);
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.ofEpochMilli(millis.get()); }
    }

    @Test
    @DisplayName("同一用户名 60 秒内第 6 次失败被限流为 RATE_LIMITED")
    void sixthAttemptRateLimited() {
        MutableClock clock = new MutableClock();
        var svc = new LoginAttemptService(clock);
        for (int i = 0; i < 5; i++) svc.recordFailure("demo");
        var ex = assertThrows(BizException.class, () -> svc.checkAllowed("demo"));
        assertEquals(ErrorCode.RATE_LIMITED, ex.errorCode());
        // 其他用户名不受影响
        assertDoesNotThrow(() -> svc.checkAllowed("other"));
    }

    @Test
    @DisplayName("成功登录清零失败计数")
    void successClears() {
        MutableClock clock = new MutableClock();
        var svc = new LoginAttemptService(clock);
        for (int i = 0; i < 5; i++) svc.recordFailure("demo");
        svc.recordSuccess("demo");
        assertDoesNotThrow(() -> svc.checkAllowed("demo"));
    }

    @Test
    @DisplayName("窗口过期后计数失效")
    void windowExpires() {
        MutableClock clock = new MutableClock();
        var svc = new LoginAttemptService(clock);
        for (int i = 0; i < 5; i++) svc.recordFailure("demo");
        assertThrows(BizException.class, () -> svc.checkAllowed("demo"));
        clock.millis.addAndGet(61_000L);
        assertDoesNotThrow(() -> svc.checkAllowed("demo"));
    }
}
