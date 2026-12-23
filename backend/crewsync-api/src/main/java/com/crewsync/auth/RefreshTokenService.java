package com.crewsync.auth;

import com.crewsync.shared.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

@Service
public class RefreshTokenService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private final RefreshTokenRepository repository;
    private final SecurityProperties properties;
    private final Clock clock;

    public RefreshTokenService(RefreshTokenRepository repository, SecurityProperties properties, Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    public record IssuedRefreshToken(RefreshToken entity, String rawToken) {}

    public record RotationResult(User user, IssuedRefreshToken nextToken) {}

    @Transactional
    public IssuedRefreshToken issue(UUID userId) {
        Instant now = Instant.now(clock);
        String raw = generateOpaqueToken();
        RefreshToken entity = new RefreshToken(
                UUID.randomUUID(),
                userId,
                sha256Hex(raw),
                now.plus(properties.refreshCookie().ttlDays(), ChronoUnit.DAYS),
                now
        );
        repository.saveAndFlush(entity);
        return new IssuedRefreshToken(entity, raw);
    }

    /**
     * Intentionally declares noRollbackFor = ApiException.class so security revocations
     * (expired token, reuse detection, or inactive/missing account) commit even though
     * an unauthorized ApiException is thrown. Unexpected RuntimeExceptions still roll back.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public RotationResult rotate(String rawToken, Function<UUID, Optional<User>> userLookup) {
        if (rawToken == null || rawToken.isBlank()) {
            throw ApiException.unauthorized("UNAUTHENTICATED", "Refresh token is missing.");
        }
        Instant now = Instant.now(clock);
        // Pessimistic row lock (FOR UPDATE) prevents concurrent double-rotation of the same token
        RefreshToken existing = repository.findByTokenHashForUpdate(sha256Hex(rawToken))
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHENTICATED", "Invalid refresh token."));

        // Reuse detection: presenting an already-revoked token revokes the entire user token chain
        if (existing.isRevoked()) {
            repository.revokeAllActiveForUser(existing.getUserId(), now);
            throw ApiException.unauthorized("UNAUTHENTICATED", "Refresh token has already been revoked.");
        }
        if (existing.isExpired(now)) {
            existing.revoke(now, null);
            repository.saveAndFlush(existing);
            throw ApiException.unauthorized("UNAUTHENTICATED", "Refresh token has expired.");
        }

        // Verify account exists and is active BEFORE issuing any replacement token
        User user = userLookup.apply(existing.getUserId())
                .filter(User::isActive)
                .orElseThrow(() -> {
                    repository.revokeAllActiveForUser(existing.getUserId(), now);
                    return ApiException.unauthorized("UNAUTHENTICATED", "Account is unavailable.");
                });

        // Flush replacement token first so replaced_by_id FK is guaranteed valid on flush
        IssuedRefreshToken next = issue(user.getId());
        existing.revoke(now, next.entity().getId());
        repository.saveAndFlush(existing);
        return new RotationResult(user, next);
    }

    @Transactional
    public void revokeIfPresent(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        repository.findByTokenHash(sha256Hex(rawToken)).ifPresent(token -> {
            if (!token.isRevoked()) {
                token.revoke(Instant.now(clock), null);
                repository.save(token);
            }
        });
    }

    private static String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }
}
