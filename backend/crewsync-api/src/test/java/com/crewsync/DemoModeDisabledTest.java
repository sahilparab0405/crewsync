package com.crewsync;

import com.crewsync.auth.AuthController;
import com.crewsync.auth.AuthService;
import com.crewsync.auth.DemoAuthController;
import com.crewsync.auth.LoginRateLimiter;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AuthController.class, DemoAuthController.class, SettingsController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class, CorrelationIdFilter.class, LoginRateLimiter.class})
@ActiveProfiles("demo")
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
        "crewsync.security.rate-limit.login-max-per-minute=10",
        "crewsync.demo.public-access-enabled=false",
        "crewsync.demo.read-only=false"
})
class DemoModeDisabledTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private AuthService authService;
    @MockitoBean private SettingsService settingsService;

    @Test
    void demoLoginIsUnavailableWhenDisabled() throws Exception {
        mockMvc.perform(post("/api/v1/auth/demo-login")
                        .header("Origin", "http://localhost:8080")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"MANAGER\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void mutationsRemainAllowedWhenReadOnlyIsFalse() throws Exception {
        when(settingsService.update(any(), any())).thenReturn(new SettingsDtos.SettingsResponse(
                "Harbour Hearth Bistro", "Asia/Kolkata", 600, 540, 2880, 2400, 14, (short) 2, 120, Instant.now()));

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
                .andExpect(status().isOk());
    }
}
