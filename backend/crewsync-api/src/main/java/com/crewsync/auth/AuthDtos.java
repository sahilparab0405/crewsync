package com.crewsync.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    public record LoginRequest(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(min = 1, max = 128) String password
    ) {}

    public record DemoLoginRequest(
            @NotNull Role role
    ) {}

    public record UserSummary(
            UUID id,
            String email,
            String fullName,
            Role role,
            UUID employeeId
    ) {
        public static UserSummary from(User user) {
            return new UserSummary(
                    user.getId(),
                    user.getEmail(),
                    user.getFullName(),
                    user.getRole(),
                    user.getEmployeeId()
            );
        }
    }

    public record AuthResponse(String accessToken, UserSummary user, boolean demoReadOnly) {
        public AuthResponse(String accessToken, UserSummary user) {
            this(accessToken, user, false);
        }
    }
}
