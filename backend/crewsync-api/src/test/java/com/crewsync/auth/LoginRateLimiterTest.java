package com.crewsync.auth;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class LoginRateLimiterTest {

    @Test
    void allowsConfiguredLimitThenBlocksUntilWindowExpires() {
        AtomicReference<Instant> current = new AtomicReference<>(Instant.parse("2026-12-22T06:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return current.get(); }
        };

        SecurityProperties props = new SecurityProperties(
                new SecurityProperties.Jwt("0123456789abcdef0123456789abcdef", 15, "crewsync"),
                new SecurityProperties.RefreshCookie("crewsync_refresh", 7, false, "Lax", "/api/v1/auth"),
                List.of(),
                new SecurityProperties.RateLimit(3)
        );
        LoginRateLimiter limiter = new LoginRateLimiter(props, mutableClock);

        assertThat(limiter.tryAcquire("127.0.0.1")).isTrue();
        assertThat(limiter.tryAcquire("127.0.0.1")).isTrue();
        assertThat(limiter.tryAcquire("127.0.0.1")).isTrue();
        assertThat(limiter.tryAcquire("127.0.0.1")).isFalse();
        assertThat(limiter.tryAcquire("10.0.0.2")).isTrue(); // separate IP unaffected

        current.set(current.get().plusSeconds(61));
        assertThat(limiter.tryAcquire("127.0.0.1")).isTrue();
    }
}
