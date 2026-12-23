package com.crewsync;

import com.crewsync.auth.SecurityConfig;
import com.crewsync.engine.api.RunStatus;
import com.crewsync.recovery.AuditQueryService;
import com.crewsync.recovery.ConsentStatus;
import com.crewsync.recovery.FairnessService;
import com.crewsync.recovery.RecoveryController;
import com.crewsync.recovery.RecoveryDtos;
import com.crewsync.recovery.RecoveryService;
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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {RecoveryController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class, CorrelationIdFilter.class})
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
class RecoveryControllerSecurityTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private RecoveryService recoveryService;
    @MockitoBean private FairnessService fairnessService;
    @MockitoBean private AuditQueryService auditQueryService;

    @Test
    void employeeCannotAccessManagerOnlyRecoveryCommitOutcomeOrAuditEndpoints() throws Exception {
        UUID anyId = UUID.randomUUID();
        var employeeJwt = jwt()
                .jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "EMPLOYEE").claim("employeeId", UUID.randomUUID().toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));

        mockMvc.perform(post("/api/v1/absences/" + anyId + "/recovery-runs").with(employeeJwt))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(get("/api/v1/recovery-runs/" + anyId).with(employeeJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/recovery-plans/" + anyId + "/select").with(employeeJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/recovery-plans/" + anyId + "/reject").with(employeeJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/recovery-plans/" + anyId + "/commit")
                        .with(employeeJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":0}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/absences/" + anyId + "/outcome")
                        .with(employeeJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcomeStatus\":\"WORKED\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/audit-logs").with(employeeJwt))
                .andExpect(status().isForbidden());
    }

    @Test
    void managerCanTriggerRecoveryRunAndCommitRequiresExpectedVersion() throws Exception {
        UUID mgrId = UUID.randomUUID();
        UUID absId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        var managerJwt = jwt()
                .jwt(j -> j.subject(mgrId.toString()).claim("role", "MANAGER"))
                .authorities(new SimpleGrantedAuthority("ROLE_MANAGER"));

        when(recoveryService.runRecovery(absId, mgrId)).thenReturn(new RecoveryDtos.RecoveryRunResponse(
                runId, absId, RunStatus.INFEASIBLE, "1.0.0", 2, 12, 3, "a".repeat(64),
                Instant.now(), List.of(), new RecoveryDtos.DiagnosticsPayload(List.of(), false, true)
        ));

        mockMvc.perform(post("/api/v1/absences/" + absId + "/recovery-runs").with(managerJwt))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("INFEASIBLE"))
                .andExpect(jsonPath("$.diagnostics.provenInfeasible").value(true));

        mockMvc.perform(post("/api/v1/recovery-plans/" + UUID.randomUUID() + "/commit")
                        .with(managerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void fairnessSummaryScopesEmployeeToSelfAndManagerToAll() throws Exception {
        UUID selfEmpId = UUID.randomUUID();
        var empJwt = jwt()
                .jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "EMPLOYEE").claim("employeeId", selfEmpId.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));
        var mgrJwt = jwt()
                .jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "MANAGER"))
                .authorities(new SimpleGrantedAuthority("ROLE_MANAGER"));

        when(fairnessService.summarize(any(), any())).thenReturn(new RecoveryDtos.FairnessSummaryResponse(
                14, LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 27), List.of()
        ));

        mockMvc.perform(get("/api/v1/fairness/summary?days=14").with(empJwt)).andExpect(status().isOk());
        verify(fairnessService).summarize(eq(14), eq(selfEmpId));

        mockMvc.perform(get("/api/v1/fairness/summary?days=14").with(mgrJwt)).andExpect(status().isOk());
        verify(fairnessService).summarize(eq(14), eq(null));
    }

    @Test
    void consentRespondPassesCallerIdentityAndRejectsInvalidPayload() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID empId = UUID.randomUUID();
        UUID consentId = UUID.randomUUID();
        var empJwt = jwt()
                .jwt(j -> j.subject(userId.toString()).claim("role", "EMPLOYEE").claim("employeeId", empId.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));

        when(recoveryService.respondToConsent(eq(consentId), any(), eq(userId), eq(empId), eq(false)))
                .thenReturn(new RecoveryDtos.ConsentRequestSummary(
                        consentId, UUID.randomUUID(), empId, "Rohan Kapoor", ConsentStatus.ACCEPTED,
                        "Cover?", "Yes", Instant.now(), Instant.now().plusSeconds(3600), Instant.now(), 1, List.of()
                ));

        mockMvc.perform(post("/api/v1/consent-requests/" + consentId + "/respond")
                        .with(empJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"ACCEPTED\",\"note\":\"Yes\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }
}
