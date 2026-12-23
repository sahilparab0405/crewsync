package com.crewsync;

import com.crewsync.absence.AbsenceController;
import com.crewsync.absence.AbsenceService;
import com.crewsync.auth.AuthController;
import com.crewsync.auth.AuthDtos;
import com.crewsync.auth.AuthService;
import com.crewsync.auth.DemoAuthController;
import com.crewsync.auth.LoginRateLimiter;
import com.crewsync.auth.Role;
import com.crewsync.auth.SecurityConfig;
import com.crewsync.recovery.AuditQueryService;
import com.crewsync.recovery.FairnessService;
import com.crewsync.recovery.RecoveryController;
import com.crewsync.recovery.RecoveryService;
import com.crewsync.scheduling.SchedulingService;
import com.crewsync.scheduling.ShiftController;
import com.crewsync.settings.SettingsController;
import com.crewsync.settings.SettingsDtos;
import com.crewsync.settings.SettingsService;
import com.crewsync.shared.CorrelationIdFilter;
import com.crewsync.shared.GlobalExceptionHandler;
import com.crewsync.workforce.EmployeeController;
import com.crewsync.workforce.EmployeeService;
import com.crewsync.workforce.ResponsibilityController;
import com.crewsync.workforce.ResponsibilityService;
import com.crewsync.workforce.SkillController;
import com.crewsync.workforce.SkillService;
import jakarta.servlet.http.Cookie;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        AuthController.class,
        DemoAuthController.class,
        SettingsController.class,
        AbsenceController.class,
        RecoveryController.class,
        ShiftController.class,
        EmployeeController.class,
        ResponsibilityController.class,
        SkillController.class
})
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
        "crewsync.security.rate-limit.login-max-per-minute=3",
        "crewsync.demo.public-access-enabled=true",
        "crewsync.demo.read-only=true"
})
class DemoModeEnabledTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private AuthService authService;
    @MockitoBean private SettingsService settingsService;
    @MockitoBean private AbsenceService absenceService;
    @MockitoBean private RecoveryService recoveryService;
    @MockitoBean private FairnessService fairnessService;
    @MockitoBean private AuditQueryService auditQueryService;
    @MockitoBean private SchedulingService schedulingService;
    @MockitoBean private EmployeeService employeeService;
    @MockitoBean private ResponsibilityService responsibilityService;
    @MockitoBean private SkillService skillService;

    @Test
    void demoLoginWorksForManagerAndEmployeeWithCookieAndFlag() throws Exception {
        AuthDtos.UserSummary manager = new AuthDtos.UserSummary(
                UUID.randomUUID(), "manager@harbourhearth.demo", "Harbour Hearth Manager", Role.MANAGER, null);
        when(authService.demoLogin(Role.MANAGER)).thenReturn(new AuthService.LoginOutcome(
                new AuthDtos.AuthResponse("mgr-jwt", manager, true), "mgr-refresh"));

        mockMvc.perform(post("/api/v1/auth/demo-login")
                        .header("Origin", "http://localhost:8080")
                        .header("X-Forwarded-For", "198.51.100.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"MANAGER\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andExpect(jsonPath("$.accessToken").value("mgr-jwt"))
                .andExpect(jsonPath("$.demoReadOnly").value(true))
                .andExpect(jsonPath("$.user.role").value("MANAGER"));

        AuthDtos.UserSummary rohan = new AuthDtos.UserSummary(
                UUID.randomUUID(), "rohan@harbourhearth.demo", "Rohan Kapoor", Role.EMPLOYEE, UUID.randomUUID());
        when(authService.demoLogin(Role.EMPLOYEE)).thenReturn(new AuthService.LoginOutcome(
                new AuthDtos.AuthResponse("emp-jwt", rohan, true), "emp-refresh"));

        mockMvc.perform(post("/api/v1/auth/demo-login")
                        .header("Origin", "http://localhost:8080")
                        .header("X-Forwarded-For", "198.51.100.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"EMPLOYEE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demoReadOnly").value(true))
                .andExpect(jsonPath("$.user.email").value("rohan@harbourhearth.demo"))
                .andExpect(jsonPath("$.user.role").value("EMPLOYEE"));
    }

    @Test
    void demoLoginRejectsInvalidRoleMissingRoleDisallowedOriginAndCrossSite() throws Exception {
        mockMvc.perform(post("/api/v1/auth/demo-login")
                        .header("Origin", "http://localhost:8080")
                        .header("X-Forwarded-For", "198.51.100.3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        mockMvc.perform(post("/api/v1/auth/demo-login")
                        .header("Origin", "http://localhost:8080")
                        .header("X-Forwarded-For", "198.51.100.4")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/v1/auth/demo-login")
                        .header("X-Forwarded-For", "198.51.100.5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"MANAGER\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/v1/auth/demo-login")
                        .header("Origin", "https://evil.example.com")
                        .header("X-Forwarded-For", "198.51.100.6")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"MANAGER\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/v1/auth/demo-login")
                        .header("Origin", "http://localhost:8080")
                        .header("Sec-Fetch-Site", "cross-site")
                        .header("X-Forwarded-For", "198.51.100.7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"MANAGER\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void demoLoginIsRateLimitedPerClientIp() throws Exception {
        AuthDtos.UserSummary manager = new AuthDtos.UserSummary(
                UUID.randomUUID(), "manager@harbourhearth.demo", "Manager", Role.MANAGER, null);
        when(authService.demoLogin(Role.MANAGER)).thenReturn(new AuthService.LoginOutcome(
                new AuthDtos.AuthResponse("mgr-jwt", manager, true), "mgr-refresh"));

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/auth/demo-login")
                            .header("Origin", "http://localhost:8080")
                            .header("X-Forwarded-For", "198.51.100.99")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"role\":\"MANAGER\"}"))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(post("/api/v1/auth/demo-login")
                        .header("Origin", "http://localhost:8080")
                        .header("X-Forwarded-For", "198.51.100.99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"MANAGER\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void readOnlyFilterBlocksAll18OperationalMutationRoutesWithCorrelationId() throws Exception {
        String id = UUID.randomUUID().toString();
        String id2 = UUID.randomUUID().toString();
        List<MockHttpServletRequestBuilder> mutations = List.of(
                post("/api/v1/absences"),
                post("/api/v1/absences/" + id + "/recovery-runs"),
                post("/api/v1/absences/" + id + "/outcome"),
                post("/api/v1/recovery-plans/" + id + "/select"),
                post("/api/v1/recovery-plans/" + id + "/reject"),
                post("/api/v1/recovery-plans/" + id + "/commit"),
                post("/api/v1/consent-requests/" + id + "/respond"),
                post("/api/v1/shifts"),
                put("/api/v1/shifts/" + id),
                patch("/api/v1/shifts/" + id + "/cancel"),
                put("/api/v1/settings"),
                post("/api/v1/employees"),
                put("/api/v1/employees/" + id),
                put("/api/v1/employees/" + id + "/skills"),
                post("/api/v1/employees/" + id + "/availability"),
                delete("/api/v1/employees/" + id + "/availability/" + id2),
                post("/api/v1/responsibilities"),
                post("/api/v1/skills")
        );

        for (int i = 0; i < mutations.size(); i++) {
            String cid = "ro-cid-" + i;
            mockMvc.perform(mutations.get(i)
                            .header("X-Correlation-Id", cid)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}")
                            .with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "MANAGER"))
                                    .authorities(new SimpleGrantedAuthority("ROLE_MANAGER"))))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string("X-Correlation-Id", cid))
                    .andExpect(jsonPath("$.code").value("DEMO_READ_ONLY"))
                    .andExpect(jsonPath("$.correlationId").value(cid));
        }
    }

    @Test
    void readOnlyFilterRunsAfterAuthenticationSoUnauthenticatedMutationsReturn401() throws Exception {
        mockMvc.perform(put("/api/v1/settings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void getEndpointsAndAuthLifecycleRemainFunctionalInReadOnlyMode() throws Exception {
        when(settingsService.get()).thenReturn(new SettingsDtos.SettingsResponse(
                "Harbour Hearth Bistro", "Asia/Kolkata", 600, 540, 2880, 2400, 14, (short) 2, 120, Instant.now()));

        mockMvc.perform(get("/api/v1/settings")
                        .with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "MANAGER"))
                                .authorities(new SimpleGrantedAuthority("ROLE_MANAGER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.restaurantName").value("Harbour Hearth Bistro"));

        AuthDtos.UserSummary user = new AuthDtos.UserSummary(UUID.randomUUID(), "mgr@crewsync.local", "Manager", Role.MANAGER, null);
        when(authService.login(any())).thenReturn(new AuthService.LoginOutcome(
                new AuthDtos.AuthResponse("normal-jwt", user, true), "normal-refresh"));
        when(authService.refresh(any())).thenReturn(new AuthService.LoginOutcome(
                new AuthDtos.AuthResponse("refreshed-jwt", user, true), "next-refresh"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.50")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"mgr@crewsync.local\",\"password\":\"secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("normal-jwt"));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("Origin", "http://localhost:8080")
                        .cookie(new Cookie("crewsync_refresh", "normal-refresh")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("refreshed-jwt"));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Origin", "http://localhost:8080"))
                .andExpect(status().isNoContent());
    }
}
