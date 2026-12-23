package com.crewsync.auth;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class LoginRateLimiter {

    private static final long WINDOW_SECONDS = 60;
    private final ConcurrentHashMap<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();
    private final int maxPerMinute;
    private final Clock clock;

    public LoginRateLimiter(SecurityProperties properties, Clock clock) {
        this.maxPerMinute = Math.max(1, properties.rateLimit().loginMaxPerMinute());
        this.clock = clock;
    }

    public boolean tryAcquire(String key) {
        Instant now = Instant.now(clock);
        Instant cutoff = now.minusSeconds(WINDOW_SECONDS);
        Deque<Instant> window = attempts.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && !window.peekFirst().isAfter(cutoff)) {
                window.pollFirst();
            }
            if (window.size() >= maxPerMinute) {
                return false;
            }
            window.addLast(now);
            return true;
        }
    }
}
