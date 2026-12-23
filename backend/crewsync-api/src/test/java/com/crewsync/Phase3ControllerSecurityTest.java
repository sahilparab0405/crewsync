package com.crewsync;

import com.crewsync.absence.AbsenceController;
import com.crewsync.absence.AbsenceService;
import com.crewsync.auth.SecurityConfig;
import com.crewsync.scheduling.SchedulingService;
import com.crewsync.scheduling.ShiftController;
import com.crewsync.shared.CorrelationIdFilter;
import com.crewsync.shared.GlobalExceptionHandler;
import com.crewsync.workforce.Department;
import com.crewsync.workforce.EmployeeController;
import com.crewsync.workforce.EmployeeService;
import com.crewsync.workforce.ResponsibilityController;
import com.crewsync.workforce.ResponsibilityService;
import com.crewsync.workforce.SkillController;
import com.crewsync.workforce.SkillService;
import com.crewsync.workforce.WorkforceDtos;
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
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        SkillController.class,
        ResponsibilityController.class,
        EmployeeController.class,
        ShiftController.class,
        AbsenceController.class
})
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
class Phase3ControllerSecurityTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private SkillService skillService;
    @MockitoBean private ResponsibilityService responsibilityService;
    @MockitoBean private EmployeeService employeeService;
    @MockitoBean private SchedulingService schedulingService;
    @MockitoBean private AbsenceService absenceService;

    @Test
    void employeeCannotMutateSkillsOrCreateEmployeesOrAccessAbsences() throws Exception {
        UUID selfId = UUID.randomUUID();
        var employeeJwt = jwt()
                .jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "EMPLOYEE").claim("employeeId", selfId.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));

        mockMvc.perform(post("/api/v1/skills")
                        .with(employeeJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"SOUS\",\"name\":\"Sous Chef\",\"isCertification\":false}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/v1/employees")
                        .with(employeeJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeCode\":\"EMP-9\",\"fullName\":\"Test\",\"department\":\"BAR\",\"targetWeeklyMinutes\":1800,\"active\":true}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/absences").with(employeeJwt))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void employeeCanManageOnlyOwnAvailabilityAndGets403ForOthers() throws Exception {
        UUID selfId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        UUID windowId = UUID.randomUUID();

        var employeeJwt = jwt()
                .jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "EMPLOYEE").claim("employeeId", selfId.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));

        when(employeeService.listAvailability(selfId)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/employees/" + selfId + "/availability").with(employeeJwt))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/employees/" + otherId + "/availability").with(employeeJwt))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(delete("/api/v1/employees/" + otherId + "/availability/" + windowId).with(employeeJwt))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/employees/" + selfId + "/availability/" + windowId).with(employeeJwt))
                .andExpect(status().isNoContent());
    }

    @Test
    void employeeShiftListForcesMineTrueEvenWhenQueryParamIsFalse() throws Exception {
        UUID selfId = UUID.randomUUID();
        var employeeJwt = jwt()
                .jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "EMPLOYEE").claim("employeeId", selfId.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));

        when(schedulingService.list(any(), any(), any(), eq(selfId))).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/shifts?mine=false").with(employeeJwt))
                .andExpect(status().isOk());

        verify(schedulingService).list(eq(null), eq(null), eq(null), eq(selfId));
    }

    @Test
    void managerCanCreateEmployeeAndInvalidPayloadReturnsValidationProblemDetail() throws Exception {
        UUID managerUserId = UUID.randomUUID();
        UUID createdEmpId = UUID.randomUUID();
        var managerJwt = jwt()
                .jwt(j -> j.subject(managerUserId.toString()).claim("role", "MANAGER"))
                .authorities(new SimpleGrantedAuthority("ROLE_MANAGER"));

        when(employeeService.create(any(), eq(managerUserId))).thenReturn(
                new WorkforceDtos.EmployeeResponse(createdEmpId, "EMP-10", "Kiran Rao", Department.FOH,
                        1800, null, true, 0, Instant.now(), Instant.now(), List.of())
        );

        mockMvc.perform(post("/api/v1/employees")
                        .with(managerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeCode\":\"EMP-10\",\"fullName\":\"Kiran Rao\",\"department\":\"FOH\",\"targetWeeklyMinutes\":1800,\"active\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.employeeCode").value("EMP-10"));

        mockMvc.perform(post("/api/v1/skills")
                        .with(managerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"bad-code\",\"name\":\"\",\"isCertification\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors").isArray());
    }
}
