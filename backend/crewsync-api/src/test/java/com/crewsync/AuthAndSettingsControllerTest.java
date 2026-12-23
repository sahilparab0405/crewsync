package com.crewsync;

import com.crewsync.auth.AuthController;
import com.crewsync.auth.AuthDtos;
import com.crewsync.auth.AuthService;
import com.crewsync.auth.LoginRateLimiter;
import com.crewsync.auth.Role;
import com.crewsync.auth.SecurityConfig;
import com.crewsync.settings.SettingsController;
import com.crewsync.settings.SettingsDtos;
import com.crewsync.settings.SettingsService;
import com.crewsync.shared.CorrelationIdFilter;
import com.crewsync.shared.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AuthController.class, SettingsController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class, CorrelationIdFilter.class, LoginRateLimiter.class})
@TestPropertySource(properties = {
        "crewsync.security.jwt.secret=test-secret-key-must-be-at-least-32-bytes-long!!",
        "crewsync.security.jwt.access-token-ttl-minutes=15",
        "crewsync.security.jwt.issuer=crewsync",
        "crewsync.security.refresh-cookie.name=crewsync_refresh",
        "crewsync.security.refresh-cookie.ttl-days=7",
        "crewsync.security.refresh-cookie.secure=true",
        "crewsync.security.refresh-cookie.same-site=Lax",
        "crewsync.security.refresh-cookie.path=/api/v1/auth",
        "crewsync.security.allowed-origins=http://localhost:8080",
        "crewsync.security.rate-limit.login-max-per-minute=10"
})
class AuthAndSettingsControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private AuthService authService;
    @MockitoBean private SettingsService settingsService;

    @Test
    void loginSetsHttpOnlyRefreshCookieAndEchoesCorrelationId() throws Exception {
        UUID userId = UUID.randomUUID();
        AuthDtos.UserSummary user = new AuthDtos.UserSummary(userId, "mgr@crewsync.local", "Manager", Role.MANAGER, null);
        when(authService.login(any())).thenReturn(new AuthService.LoginOutcome(
                new AuthDtos.AuthResponse("access-jwt-123", user), "raw-refresh-xyz"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Correlation-Id", "cid-test-1")
                        .content("{\"email\":\"mgr@crewsync.local\",\"password\":\"pass123\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "cid-test-1"))
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=Lax")))
                .andExpect(header().string("Set-Cookie", containsString("Path=/api/v1/auth")))
                .andExpect(jsonPath("$.accessToken").value("access-jwt-123"))
                .andExpect(jsonPath("$.user.role").value("MANAGER"));
    }

    @Test
    void meRequiresAuthenticationAndReturnsProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.correlationId").exists());
    }

    @Test
    void employeeCanReadSettingsButCannotUpdateSettings() throws Exception {
        SettingsDtos.SettingsResponse resp = new SettingsDtos.SettingsResponse(
                "Harbour Hearth Bistro", "Asia/Kolkata", 600, 540, 2880, 2400, 14, (short) 2, 120, Instant.now());
        when(settingsService.get()).thenReturn(resp);

        mockMvc.perform(get("/api/v1/settings")
                        .with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "EMPLOYEE"))
                                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxWeeklyMinutes").value(2880))
                .andExpect(jsonPath("$.overtimeThresholdWeeklyMinutes").value(2400));

        mockMvc.perform(put("/api/v1/settings")
                        .with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "EMPLOYEE"))
                                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "restaurantName": "Harbour Hearth Bistro",
                                  "timezone": "Asia/Kolkata",
                                  "minRestMinutes": 600,
                                  "maxDailyMinutes": 540,
                                  "maxWeeklyMinutes": 2880,
                                  "overtimeThresholdWeeklyMinutes": 2400,
                                  "fairnessLookbackDays": 14,
                                  "maxChainDepth": 2,
                                  "consentTimeoutMinutes": 120
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void managerCanUpdateSettings() throws Exception {
        SettingsDtos.SettingsResponse resp = new SettingsDtos.SettingsResponse(
                "Harbour Hearth Bistro", "Asia/Kolkata", 600, 540, 2880, 2400, 14, (short) 2, 120, Instant.now());
        when(settingsService.update(any(), any())).thenReturn(resp);

        mockMvc.perform(put("/api/v1/settings")
                        .with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "MANAGER"))
                                .authorities(new SimpleGrantedAuthority("ROLE_MANAGER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "restaurantName": "Harbour Hearth Bistro",
                                  "timezone": "Asia/Kolkata",
                                  "minRestMinutes": 600,
                                  "maxDailyMinutes": 540,
                                  "maxWeeklyMinutes": 2880,
                                  "overtimeThresholdWeeklyMinutes": 2400,
                                  "fairnessLookbackDays": 14,
                                  "maxChainDepth": 2,
                                  "consentTimeoutMinutes": 120
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timezone").value("Asia/Kolkata"));
    }

    @Test
    void refreshRejectsDisallowedMissingAndCrossSiteOrigins() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("Origin", "https://evil.example.com"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("Origin", "http://localhost:8080")
                        .header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void refreshAllowsExactAllowedOrigin() throws Exception {
        UUID userId = UUID.randomUUID();
        AuthDtos.UserSummary user = new AuthDtos.UserSummary(userId, "emp@crewsync.local", "Emp", Role.EMPLOYEE, null);
        when(authService.refresh(any())).thenReturn(new AuthService.LoginOutcome(
                new AuthDtos.AuthResponse("access-jwt-456", user), "raw-refresh-next"));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("Origin", "http://localhost:8080")
                        .header("Sec-Fetch-Site", "same-origin")
                        .cookie(new jakarta.servlet.http.Cookie("crewsync_refresh", "old-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-jwt-456"));
    }

    @Test
    void logoutEnforcesOriginAndCrossSiteProtection() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Origin", "http://localhost:8080")
                        .header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Origin", "https://evil.example.com"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Origin", "http://localhost:8080"))
                .andExpect(status().isNoContent());
    }
}
