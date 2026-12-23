package com.crewsync.auth;

import com.crewsync.shared.ApiException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final Clock clock;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService,
                       Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.clock = clock;
    }

    public record LoginOutcome(AuthDtos.AuthResponse body, String rawRefreshToken) {}

    @Transactional
    public LoginOutcome login(AuthDtos.LoginRequest request) {
        User user = userRepository.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHENTICATED", "Invalid email or password."));

        if (!user.isActive() || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw ApiException.unauthorized("UNAUTHENTICATED", "Invalid email or password.");
        }

        user.recordLogin(Instant.now(clock));
        userRepository.save(user);

        String accessToken = jwtService.issueAccessToken(user);
        RefreshTokenService.IssuedRefreshToken refresh = refreshTokenService.issue(user.getId());
        return new LoginOutcome(new AuthDtos.AuthResponse(accessToken, AuthDtos.UserSummary.from(user)), refresh.rawToken());
    }

    /**
     * Must match RefreshTokenService.rotate's noRollbackFor = ApiException.class so the outer
     * transaction commits security revocations (expired, reused, or inactive account) on 401.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public LoginOutcome refresh(String rawRefreshToken) {
        RefreshTokenService.RotationResult rotation = refreshTokenService.rotate(
                rawRefreshToken,
                userRepository::findById
        );
        String accessToken = jwtService.issueAccessToken(rotation.user());
        return new LoginOutcome(
                new AuthDtos.AuthResponse(accessToken, AuthDtos.UserSummary.from(rotation.user())),
                rotation.nextToken().rawToken()
        );
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenService.revokeIfPresent(rawRefreshToken);
    }

    @Transactional(readOnly = true)
    public AuthDtos.UserSummary currentUser(UUID userId) {
        User user = userRepository.findById(userId)
                .filter(User::isActive)
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHENTICATED", "Account is unavailable."));
        return AuthDtos.UserSummary.from(user);
    }
}
