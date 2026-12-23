package com.crewsync.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "crewsync.security")
public record SecurityProperties(
        Jwt jwt,
        RefreshCookie refreshCookie,
        List<String> allowedOrigins,
        RateLimit rateLimit
) {
    public record Jwt(String secret, long accessTokenTtlMinutes, String issuer) {}
    public record RefreshCookie(String name, long ttlDays, boolean secure, String sameSite, String path) {}
    public record RateLimit(int loginMaxPerMinute) {}
}
