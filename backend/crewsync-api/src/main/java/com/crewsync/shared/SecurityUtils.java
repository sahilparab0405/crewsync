package com.crewsync.shared;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;
import java.util.UUID;

public final class SecurityUtils {

    private SecurityUtils() {}

    public static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    public static boolean isManager(Jwt jwt) {
        return "MANAGER".equals(jwt.getClaimAsString("role"));
    }

    public static Optional<UUID> employeeId(Jwt jwt) {
        String claim = jwt.getClaimAsString("employeeId");
        if (claim == null || claim.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(UUID.fromString(claim));
    }

    public static void requireManagerOrSelf(Jwt jwt, UUID targetEmployeeId) {
        if (isManager(jwt)) {
            return;
        }
        UUID selfId = employeeId(jwt).orElseThrow(() ->
                ApiException.forbidden("FORBIDDEN", "Your account is not linked to an employee profile."));
        if (!selfId.equals(targetEmployeeId)) {
            throw ApiException.forbidden("FORBIDDEN", "You may only access your own employee record.");
        }
    }
}
