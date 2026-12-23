package com.crewsync.auth;

import com.crewsync.shared.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T06:30:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock private UserRepository userRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtService jwtService;

    private RefreshTokenService refreshTokenService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        SecurityProperties props = new SecurityProperties(
                new SecurityProperties.Jwt("0123456789abcdef0123456789abcdef", 15, "crewsync"),
                new SecurityProperties.RefreshCookie("crewsync_refresh", 7, false, "Lax", "/api/v1/auth"),
                List.of("http://localhost:8080"),
                new SecurityProperties.RateLimit(10)
        );
        refreshTokenService = new RefreshTokenService(refreshTokenRepository, props, clock);
        authService = new AuthService(userRepository, passwordEncoder, jwtService, refreshTokenService, clock);
    }

    @Test
    void loginReturnsAccessTokenAndStoresHashedRefreshToken() {
        UUID userId = UUID.randomUUID();
        User user = new User(userId, null, "mgr@crewsync.local", "hashed", "Manager", Role.MANAGER, true, NOW);
        when(userRepository.findByEmailIgnoreCase("mgr@crewsync.local")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("secret", "hashed")).thenReturn(true);
        when(jwtService.issueAccessToken(user)).thenReturn("jwt-abc");

        AuthService.LoginOutcome outcome = authService.login(new AuthDtos.LoginRequest("mgr@crewsync.local", "secret"));

        assertThat(outcome.body().accessToken()).isEqualTo("jwt-abc");
        assertThat(outcome.body().user().role()).isEqualTo(Role.MANAGER);
        assertThat(outcome.rawRefreshToken()).isNotBlank();

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getTokenHash()).isEqualTo(RefreshTokenService.sha256Hex(outcome.rawRefreshToken()));
        assertThat(saved.getValue().getTokenHash()).isNotEqualTo(outcome.rawRefreshToken());
        assertThat(user.getLastLoginAt()).isEqualTo(NOW);
    }

    @Test
    void loginRejectsWrongPasswordOrInactiveUser() {
        User inactive = new User(UUID.randomUUID(), null, "off@crewsync.local", "hashed", "Off", Role.EMPLOYEE, false, NOW);
        when(userRepository.findByEmailIgnoreCase("off@crewsync.local")).thenReturn(Optional.of(inactive));

        assertThatThrownBy(() -> authService.login(new AuthDtos.LoginRequest("off@crewsync.local", "secret")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Invalid email or password");
    }

    @Test
    void refreshRotatesValidTokenAndMarksOldRevoked() {
        UUID userId = UUID.randomUUID();
        String raw = "raw-valid-token";
        RefreshToken existing = new RefreshToken(UUID.randomUUID(), userId, RefreshTokenService.sha256Hex(raw), NOW.plusSeconds(3600), NOW);
        User user = new User(userId, null, "emp@crewsync.local", "h", "Emp", Role.EMPLOYEE, true, NOW);

        when(refreshTokenRepository.findByTokenHashForUpdate(RefreshTokenService.sha256Hex(raw))).thenReturn(Optional.of(existing));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(jwtService.issueAccessToken(user)).thenReturn("jwt-next");

        AuthService.LoginOutcome outcome = authService.refresh(raw);

        assertThat(outcome.body().accessToken()).isEqualTo("jwt-next");
        assertThat(outcome.rawRefreshToken()).isNotEqualTo(raw);
        assertThat(existing.isRevoked()).isTrue();
        assertThat(existing.getReplacedById()).isNotNull();
    }

    @Test
    void refreshReuseOfRevokedTokenRevokesAllActiveTokensForUser() {
        UUID userId = UUID.randomUUID();
        String raw = "reused-token";
        RefreshToken revoked = new RefreshToken(UUID.randomUUID(), userId, RefreshTokenService.sha256Hex(raw), NOW.plusSeconds(3600), NOW);
        revoked.revoke(NOW.minusSeconds(10), UUID.randomUUID());

        when(refreshTokenRepository.findByTokenHashForUpdate(RefreshTokenService.sha256Hex(raw))).thenReturn(Optional.of(revoked));

        assertThatThrownBy(() -> authService.refresh(raw))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("already been revoked");

        verify(refreshTokenRepository).revokeAllActiveForUser(userId, NOW);
    }

    @Test
    void refreshInactiveUserRevokesAllActiveTokensAndNeverCreatesReplacement() {
        UUID userId = UUID.randomUUID();
        String raw = "valid-token-for-deactivated-user";
        RefreshToken existing = new RefreshToken(UUID.randomUUID(), userId, RefreshTokenService.sha256Hex(raw), NOW.plusSeconds(3600), NOW);
        User inactive = new User(userId, null, "off@crewsync.local", "h", "Off", Role.EMPLOYEE, false, NOW);

        when(refreshTokenRepository.findByTokenHashForUpdate(RefreshTokenService.sha256Hex(raw))).thenReturn(Optional.of(existing));
        when(userRepository.findById(userId)).thenReturn(Optional.of(inactive));

        assertThatThrownBy(() -> authService.refresh(raw))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Account is unavailable");

        verify(refreshTokenRepository).revokeAllActiveForUser(userId, NOW);
        verify(refreshTokenRepository, org.mockito.Mockito.never()).saveAndFlush(any(RefreshToken.class));
    }

    @Test
    void logoutRevokesMatchingRefreshToken() {
        String raw = "logout-token";
        RefreshToken existing = new RefreshToken(UUID.randomUUID(), UUID.randomUUID(), RefreshTokenService.sha256Hex(raw), NOW.plusSeconds(3600), NOW);
        when(refreshTokenRepository.findByTokenHash(RefreshTokenService.sha256Hex(raw))).thenReturn(Optional.of(existing));

        authService.logout(raw);

        assertThat(existing.isRevoked()).isTrue();
        verify(refreshTokenRepository).save(any(RefreshToken.class));
    }

    @Test
    void demoLoginMapsStrictlyToIntendedAccountsAndSetsReadOnlyFlag() {
        AuthService readOnlyAuthService = new AuthService(userRepository, passwordEncoder, jwtService, refreshTokenService, clock, true);
        User manager = new User(UUID.randomUUID(), null, "manager@harbourhearth.demo", "h", "Manager", Role.MANAGER, true, NOW);
        User rohan = new User(UUID.randomUUID(), UUID.randomUUID(), "rohan@harbourhearth.demo", "h", "Rohan Kapoor", Role.EMPLOYEE, true, NOW);

        when(userRepository.findByEmailIgnoreCase("manager@harbourhearth.demo")).thenReturn(Optional.of(manager));
        when(userRepository.findByEmailIgnoreCase("rohan@harbourhearth.demo")).thenReturn(Optional.of(rohan));
        when(jwtService.issueAccessToken(manager)).thenReturn("jwt-demo-mgr");
        when(jwtService.issueAccessToken(rohan)).thenReturn("jwt-demo-emp");

        AuthService.LoginOutcome mgrOut = readOnlyAuthService.demoLogin(Role.MANAGER);
        assertThat(mgrOut.body().accessToken()).isEqualTo("jwt-demo-mgr");
        assertThat(mgrOut.body().user().email()).isEqualTo("manager@harbourhearth.demo");
        assertThat(mgrOut.body().demoReadOnly()).isTrue();

        AuthService.LoginOutcome empOut = readOnlyAuthService.demoLogin(Role.EMPLOYEE);
        assertThat(empOut.body().accessToken()).isEqualTo("jwt-demo-emp");
        assertThat(empOut.body().user().email()).isEqualTo("rohan@harbourhearth.demo");
        assertThat(empOut.body().demoReadOnly()).isTrue();

        assertThatThrownBy(() -> readOnlyAuthService.demoLogin(null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Demo role is required");
    }
}
