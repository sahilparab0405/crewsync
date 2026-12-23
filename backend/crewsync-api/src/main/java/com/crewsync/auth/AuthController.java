package com.crewsync.auth;

import com.crewsync.shared.ApiException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final LoginRateLimiter loginRateLimiter;
    private final SecurityProperties properties;

    public AuthController(AuthService authService,
                          LoginRateLimiter loginRateLimiter,
                          SecurityProperties properties) {
        this.authService = authService;
        this.loginRateLimiter = loginRateLimiter;
        this.properties = properties;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthDtos.AuthResponse> login(@Valid @RequestBody AuthDtos.LoginRequest request,
                                                       HttpServletRequest httpRequest,
                                                       HttpServletResponse httpResponse) {
        String clientIp = extractClientIp(httpRequest);
        if (!loginRateLimiter.tryAcquire(clientIp)) {
            throw ApiException.rateLimited("Too many login attempts. Please wait a minute and try again.");
        }

        AuthService.LoginOutcome outcome = authService.login(request);
        writeRefreshCookie(httpResponse, outcome.rawRefreshToken(), Duration.ofDays(properties.refreshCookie().ttlDays()));
        return ResponseEntity.ok(outcome.body());
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthDtos.AuthResponse> refresh(HttpServletRequest httpRequest,
                                                         HttpServletResponse httpResponse) {
        verifyAllowedOrigin(httpRequest);
        String rawCookie = readRefreshCookie(httpRequest);
        AuthService.LoginOutcome outcome = authService.refresh(rawCookie);
        writeRefreshCookie(httpResponse, outcome.rawRefreshToken(), Duration.ofDays(properties.refreshCookie().ttlDays()));
        return ResponseEntity.ok(outcome.body());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest httpRequest,
                                       HttpServletResponse httpResponse) {
        verifyAllowedOrigin(httpRequest);
        authService.logout(readRefreshCookie(httpRequest));
        writeRefreshCookie(httpResponse, "", Duration.ZERO);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public ResponseEntity<AuthDtos.UserSummary> me(@AuthenticationPrincipal Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject());
        return ResponseEntity.ok(authService.currentUser(userId));
    }

    static void verifyAllowedOrigin(HttpServletRequest request, SecurityProperties properties) {
        String fetchSite = request.getHeader("Sec-Fetch-Site");
        if ("cross-site".equalsIgnoreCase(fetchSite)) {
            throw ApiException.forbidden("FORBIDDEN", "Cross-site request is not allowed.");
        }
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin == null || origin.isBlank()
                || properties.allowedOrigins() == null
                || !properties.allowedOrigins().contains(origin)) {
            throw ApiException.forbidden("FORBIDDEN", "Origin is required and must be allowed.");
        }
    }

    private void verifyAllowedOrigin(HttpServletRequest request) {
        verifyAllowedOrigin(request, properties);
    }

    private String readRefreshCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        String cookieName = properties.refreshCookie().name();
        return Arrays.stream(cookies)
                .filter(c -> cookieName.equals(c.getName()))
                .map(Cookie::getValue)
                .findFirst()
                .orElse(null);
    }

    static void writeRefreshCookie(HttpServletResponse response, SecurityProperties properties, String value, Duration maxAge) {
        SecurityProperties.RefreshCookie cfg = properties.refreshCookie();
        ResponseCookie cookie = ResponseCookie.from(cfg.name(), value)
                .httpOnly(true)
                .secure(cfg.secure())
                .sameSite(cfg.sameSite())
                .path(cfg.path())
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void writeRefreshCookie(HttpServletResponse response, String value, Duration maxAge) {
        writeRefreshCookie(response, properties, value, maxAge);
    }

    static String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
