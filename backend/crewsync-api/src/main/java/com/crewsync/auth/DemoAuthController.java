package com.crewsync.auth;

import com.crewsync.shared.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * One-click recruiter demo login endpoint.
 * Active ONLY under Spring profile 'demo' AND crewsync.demo.public-access-enabled=true.
 */
@RestController
@RequestMapping("/api/v1/auth")
@Profile("demo")
@ConditionalOnProperty(prefix = "crewsync.demo", name = "public-access-enabled", havingValue = "true")
public class DemoAuthController {

    private final AuthService authService;
    private final LoginRateLimiter loginRateLimiter;
    private final SecurityProperties properties;

    public DemoAuthController(AuthService authService,
                              LoginRateLimiter loginRateLimiter,
                              SecurityProperties properties) {
        this.authService = authService;
        this.loginRateLimiter = loginRateLimiter;
        this.properties = properties;
    }

    @PostMapping("/demo-login")
    public ResponseEntity<AuthDtos.AuthResponse> demoLogin(@Valid @RequestBody AuthDtos.DemoLoginRequest request,
                                                           HttpServletRequest httpRequest,
                                                           HttpServletResponse httpResponse) {
        AuthController.verifyAllowedOrigin(httpRequest, properties);
        String clientIp = AuthController.extractClientIp(httpRequest);
        if (!loginRateLimiter.tryAcquire(clientIp)) {
            throw ApiException.rateLimited("Too many login attempts. Please wait a minute and try again.");
        }

        AuthService.LoginOutcome outcome = authService.demoLogin(request.role());
        AuthController.writeRefreshCookie(
                httpResponse,
                properties,
                outcome.rawRefreshToken(),
                Duration.ofDays(properties.refreshCookie().ttlDays())
        );
        return ResponseEntity.ok(outcome.body());
    }
}
