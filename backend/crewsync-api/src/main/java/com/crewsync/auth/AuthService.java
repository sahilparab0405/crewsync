package com.crewsync.auth;

import com.crewsync.shared.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class AuthService {

    static final String DEMO_MANAGER_EMAIL = "manager@harbourhearth.demo";
    static final String DEMO_EMPLOYEE_EMAIL = "rohan@harbourhearth.demo";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final Clock clock;
    private final boolean demoReadOnly;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService,
                       Clock clock) {
        this(userRepository, passwordEncoder, jwtService, refreshTokenService, clock, false);
    }

    @Autowired
    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService,
                       Clock clock,
                       DemoProperties demoProperties) {
        this(userRepository, passwordEncoder, jwtService, refreshTokenService, clock,
                demoProperties != null && demoProperties.readOnly());
    }

    AuthService(UserRepository userRepository,
                PasswordEncoder passwordEncoder,
                JwtService jwtService,
                RefreshTokenService refreshTokenService,
                Clock clock,
                boolean demoReadOnly) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.clock = clock;
        this.demoReadOnly = demoReadOnly;
    }

    public record LoginOutcome(AuthDtos.AuthResponse body, String rawRefreshToken) {}

    @Transactional
    public LoginOutcome login(AuthDtos.LoginRequest request) {
        User user = userRepository.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHENTICATED", "Invalid email or password."));

        if (!user.isActive() || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw ApiException.unauthorized("UNAUTHENTICATED", "Invalid email or password.");
        }

        return issueSession(user);
    }

    @Transactional
    public LoginOutcome demoLogin(Role role) {
        if (role == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Demo role is required.");
        }
        String targetEmail = switch (role) {
            case MANAGER -> DEMO_MANAGER_EMAIL;
            case EMPLOYEE -> DEMO_EMPLOYEE_EMAIL;
        };
        User user = userRepository.findByEmailIgnoreCase(targetEmail)
                .filter(User::isActive)
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHENTICATED", "Demo account is unavailable."));
        return issueSession(user);
    }

    private LoginOutcome issueSession(User user) {
        user.recordLogin(Instant.now(clock));
        userRepository.save(user);

        String accessToken = jwtService.issueAccessToken(user);
        RefreshTokenService.IssuedRefreshToken refresh = refreshTokenService.issue(user.getId());
        return new LoginOutcome(
                new AuthDtos.AuthResponse(accessToken, AuthDtos.UserSummary.from(user), demoReadOnly),
                refresh.rawToken()
        );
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
                new AuthDtos.AuthResponse(accessToken, AuthDtos.UserSummary.from(rotation.user()), demoReadOnly),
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
