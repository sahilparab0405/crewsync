package com.crewsync.auth;

import com.crewsync.shared.ApiException;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies real Spring TransactionInterceptor commit/rollback behavior for RefreshTokenService
 * and AuthService.refresh (unit mocks alone bypass Spring's @Transactional proxy).
 */
class RefreshTokenTransactionAndLockTest {

    private static final Instant NOW = Instant.parse("2026-12-22T07:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private final SecurityProperties props = new SecurityProperties(
            new SecurityProperties.Jwt("0123456789abcdef0123456789abcdef", 15, "crewsync"),
            new SecurityProperties.RefreshCookie("crewsync_refresh", 7, false, "Lax", "/api/v1/auth"),
            List.of(),
            new SecurityProperties.RateLimit(10)
    );

    @Test
    void expiredRefreshTokenRevocationCommitsInsteadOfRollingBack() {
        RecordingTxManager txManager = new RecordingTxManager();
        RefreshTokenRepository repo = mock(RefreshTokenRepository.class);
        RefreshTokenService proxied = wrapWithTx(new RefreshTokenService(repo, props, clock), txManager);

        String raw = "expired-raw";
        RefreshToken expired = new RefreshToken(
                UUID.randomUUID(), UUID.randomUUID(), RefreshTokenService.sha256Hex(raw),
                NOW.minusSeconds(30), NOW.minusSeconds(3600)
        );
        when(repo.findByTokenHashForUpdate(RefreshTokenService.sha256Hex(raw))).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> proxied.rotate(raw, id -> Optional.empty()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("expired");

        assertThat(expired.isRevoked()).isTrue();
        verify(repo).saveAndFlush(expired);
        assertThat(txManager.commits.get()).isEqualTo(1);
        assertThat(txManager.rollbacks.get()).isEqualTo(0);
    }

    @Test
    void inactiveUserRefreshRevokesAllTokensWithoutReplacementAndCommits() {
        RecordingTxManager txManager = new RecordingTxManager();
        RefreshTokenRepository repo = mock(RefreshTokenRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        JwtService jwtService = mock(JwtService.class);

        RefreshTokenService tokenService = wrapWithTx(new RefreshTokenService(repo, props, clock), txManager);
        AuthService authService = wrapWithTx(new AuthService(userRepo, encoder, jwtService, tokenService, clock), txManager);

        UUID userId = UUID.randomUUID();
        String raw = "active-token-inactive-user";
        RefreshToken validToken = new RefreshToken(
                UUID.randomUUID(), userId, RefreshTokenService.sha256Hex(raw),
                NOW.plusSeconds(3600), NOW.minusSeconds(60)
        );
        User inactive = new User(userId, null, "off@crewsync.local", "h", "Off", Role.EMPLOYEE, false, NOW);
        when(repo.findByTokenHashForUpdate(RefreshTokenService.sha256Hex(raw))).thenReturn(Optional.of(validToken));
        when(userRepo.findById(userId)).thenReturn(Optional.of(inactive));

        assertThatThrownBy(() -> authService.refresh(raw))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Account is unavailable");

        verify(repo).revokeAllActiveForUser(userId, NOW);
        verify(repo, org.mockito.Mockito.never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
        assertThat(txManager.commits.get()).isEqualTo(1);
        assertThat(txManager.rollbacks.get()).isEqualTo(0);
    }

    @Test
    void missingUserRefreshRevokesAllTokensWithoutReplacementAndCommits() {
        RecordingTxManager txManager = new RecordingTxManager();
        RefreshTokenRepository repo = mock(RefreshTokenRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        JwtService jwtService = mock(JwtService.class);

        RefreshTokenService tokenService = wrapWithTx(new RefreshTokenService(repo, props, clock), txManager);
        AuthService authService = wrapWithTx(new AuthService(userRepo, encoder, jwtService, tokenService, clock), txManager);

        UUID userId = UUID.randomUUID();
        String raw = "active-token-missing-user";
        RefreshToken validToken = new RefreshToken(
                UUID.randomUUID(), userId, RefreshTokenService.sha256Hex(raw),
                NOW.plusSeconds(3600), NOW.minusSeconds(60)
        );
        when(repo.findByTokenHashForUpdate(RefreshTokenService.sha256Hex(raw))).thenReturn(Optional.of(validToken));
        when(userRepo.findById(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.refresh(raw))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Account is unavailable");

        verify(repo).revokeAllActiveForUser(userId, NOW);
        verify(repo, org.mockito.Mockito.never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
        assertThat(txManager.commits.get()).isEqualTo(1);
        assertThat(txManager.rollbacks.get()).isEqualTo(0);
    }

    @Test
    void reusedRevokedTokenRevokesAllActiveTokensAndCommitsEvenThroughOuterAuthService() {
        RecordingTxManager txManager = new RecordingTxManager();
        RefreshTokenRepository repo = mock(RefreshTokenRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        JwtService jwtService = mock(JwtService.class);

        RefreshTokenService tokenService = wrapWithTx(new RefreshTokenService(repo, props, clock), txManager);
        AuthService authService = wrapWithTx(new AuthService(userRepo, encoder, jwtService, tokenService, clock), txManager);

        UUID userId = UUID.randomUUID();
        String raw = "revoked-raw";
        RefreshToken revoked = new RefreshToken(
                UUID.randomUUID(), userId, RefreshTokenService.sha256Hex(raw),
                NOW.plusSeconds(3600), NOW.minusSeconds(120)
        );
        revoked.revoke(NOW.minusSeconds(60), UUID.randomUUID());
        when(repo.findByTokenHashForUpdate(RefreshTokenService.sha256Hex(raw))).thenReturn(Optional.of(revoked));

        assertThatThrownBy(() -> authService.refresh(raw))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("already been revoked");

        verify(repo).revokeAllActiveForUser(userId, NOW);
        assertThat(txManager.commits.get()).isEqualTo(1);
        assertThat(txManager.rollbacks.get()).isEqualTo(0);
    }

    @Test
    void unexpectedRuntimeExceptionStillRollsBack() {
        RecordingTxManager txManager = new RecordingTxManager();
        RefreshTokenRepository repo = mock(RefreshTokenRepository.class);
        RefreshTokenService proxied = wrapWithTx(new RefreshTokenService(repo, props, clock), txManager);

        String raw = "boom-raw";
        when(repo.findByTokenHashForUpdate(RefreshTokenService.sha256Hex(raw)))
                .thenThrow(new IllegalStateException("database unreachable"));

        assertThatThrownBy(() -> proxied.rotate(raw, id -> Optional.empty()))
                .isInstanceOf(IllegalStateException.class);

        assertThat(txManager.commits.get()).isEqualTo(0);
        assertThat(txManager.rollbacks.get()).isEqualTo(1);
    }

    @Test
    void repositoryLookupUsesPessimisticWriteLock() throws NoSuchMethodException {
        Method method = RefreshTokenRepository.class.getMethod("findByTokenHashForUpdate", String.class);
        Lock lock = method.getAnnotation(Lock.class);
        assertThat(lock).isNotNull();
        assertThat(lock.value()).isEqualTo(LockModeType.PESSIMISTIC_WRITE);
    }

    @SuppressWarnings("unchecked")
    private <T> T wrapWithTx(T target, RecordingTxManager txManager) {
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(txManager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        interceptor.afterPropertiesSet();
        factory.addAdvice(interceptor);
        return (T) factory.getProxy();
    }

    private static final class RecordingTxManager extends AbstractPlatformTransactionManager {
        final AtomicInteger commits = new AtomicInteger();
        final AtomicInteger rollbacks = new AtomicInteger();
        private final ThreadLocal<Boolean> active = ThreadLocal.withInitial(() -> false);

        @Override
        protected Object doGetTransaction() {
            return new TxHandle(active.get());
        }

        @Override
        protected boolean isExistingTransaction(Object transaction) {
            return ((TxHandle) transaction).existing;
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            active.set(true);
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            commits.incrementAndGet();
            active.remove();
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            rollbacks.incrementAndGet();
            active.remove();
        }

        private record TxHandle(boolean existing) {}
    }
}
