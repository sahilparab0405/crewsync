package com.crewsync.auth;

import com.crewsync.shared.ApiException;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Simulates PostgreSQL row-level locking (SELECT ... FOR UPDATE) across two concurrent threads
 * attempting to rotate the same refresh token simultaneously.
 */
class RefreshTokenConcurrencyTest {

    private static final Instant NOW = Instant.parse("2026-12-22T07:00:00Z");

    @Test
    void twoConcurrentRotationsCannotBothSucceed() throws Exception {
        UUID userId = UUID.randomUUID();
        String raw = "shared-refresh-token";
        String hash = RefreshTokenService.sha256Hex(raw);

        Map<UUID, RefreshToken> store = new ConcurrentHashMap<>();
        RefreshToken initial = new RefreshToken(UUID.randomUUID(), userId, hash, NOW.plusSeconds(3600), NOW);
        store.put(initial.getId(), initial);

        ReentrantLock rowLock = new ReentrantLock();
        RefreshTokenRepository repo = lockSimulatingRepository(store, rowLock);
        SecurityProperties props = new SecurityProperties(
                new SecurityProperties.Jwt("0123456789abcdef0123456789abcdef", 15, "crewsync"),
                new SecurityProperties.RefreshCookie("crewsync_refresh", 7, false, "Lax", "/api/v1/auth"),
                List.of(),
                new SecurityProperties.RateLimit(10)
        );
        RefreshTokenService service = new RefreshTokenService(repo, props, Clock.fixed(NOW, ZoneOffset.UTC));

        User activeUser = new User(userId, null, "emp@crewsync.local", "h", "Emp", Role.EMPLOYEE, true, NOW);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger unauthorizedFailures = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Runnable task = () -> {
                try {
                    startGate.await();
                    rowLock.lock(); // Mirrors PostgreSQL transaction holding FOR UPDATE row lock until commit
                    try {
                        service.rotate(raw, id -> Optional.of(activeUser));
                        successes.incrementAndGet();
                    } catch (ApiException ex) {
                        if (ex.getStatus().value() == 401) {
                            unauthorizedFailures.incrementAndGet();
                        } else {
                            throw ex;
                        }
                    } finally {
                        rowLock.unlock();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            };

            Future<?> f1 = pool.submit(task);
            Future<?> f2 = pool.submit(task);
            startGate.countDown();
            f1.get(5, TimeUnit.SECONDS);
            f2.get(5, TimeUnit.SECONDS);
        }

        assertThat(successes.get()).isEqualTo(1);
        assertThat(unauthorizedFailures.get()).isEqualTo(1);
        // Second thread hit reuse detection and revoked all active tokens for the user
        assertThat(store.values()).allMatch(RefreshToken::isRevoked);
    }

    private static RefreshTokenRepository lockSimulatingRepository(Map<UUID, RefreshToken> store, ReentrantLock rowLock) {
        return (RefreshTokenRepository) Proxy.newProxyInstance(
                RefreshTokenRepository.class.getClassLoader(),
                new Class<?>[]{RefreshTokenRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findByTokenHashForUpdate" -> {
                        if (!rowLock.isHeldByCurrentThread()) {
                            throw new IllegalStateException("Expected row lock held");
                        }
                        String targetHash = (String) args[0];
                        yield store.values().stream()
                                .filter(t -> t.getTokenHash().equals(targetHash))
                                .findFirst();
                    }
                    case "saveAndFlush", "save" -> {
                        RefreshToken token = (RefreshToken) args[0];
                        store.put(token.getId(), token);
                        yield token;
                    }
                    case "revokeAllActiveForUser" -> {
                        UUID uid = (UUID) args[0];
                        Instant now = (Instant) args[1];
                        int count = 0;
                        for (RefreshToken t : store.values()) {
                            if (t.getUserId().equals(uid) && !t.isRevoked()) {
                                t.revoke(now, null);
                                count++;
                            }
                        }
                        yield count;
                    }
                    default -> throw new UnsupportedOperationException("Unexpected repo call: " + method.getName());
                }
        );
    }
}
