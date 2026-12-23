package com.crewsync.recovery;

import com.crewsync.shared.ApiException;
import com.crewsync.shared.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class RecoveryController {

    private final RecoveryService recoveryService;
    private final FairnessService fairnessService;
    private final AuditQueryService auditQueryService;

    public RecoveryController(RecoveryService recoveryService,
                              FairnessService fairnessService,
                              AuditQueryService auditQueryService) {
        this.recoveryService = recoveryService;
        this.fairnessService = fairnessService;
        this.auditQueryService = auditQueryService;
    }

    @PostMapping("/absences/{id}/recovery-runs")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<RecoveryDtos.RecoveryRunResponse> runRecovery(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(recoveryService.runRecovery(id, SecurityUtils.userId(jwt)));
    }

    @GetMapping("/recovery-runs/{runId}")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<RecoveryDtos.RecoveryRunResponse> getRun(@PathVariable UUID runId) {
        return ResponseEntity.ok(recoveryService.getRun(runId));
    }

    @PostMapping("/recovery-plans/{planId}/select")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<RecoveryDtos.SelectPlanResponse> selectPlan(
            @PathVariable UUID planId,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(recoveryService.selectPlan(planId, SecurityUtils.userId(jwt)));
    }

    @PostMapping("/recovery-plans/{planId}/reject")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<RecoveryDtos.RejectPlanResponse> rejectPlan(
            @PathVariable UUID planId,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(recoveryService.rejectPlan(planId, SecurityUtils.userId(jwt)));
    }

    @PostMapping("/recovery-plans/{planId}/commit")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<RecoveryDtos.CommitPlanResponse> commitPlan(
            @PathVariable UUID planId,
            @Valid @RequestBody RecoveryDtos.CommitPlanRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(
                recoveryService.commitPlan(planId, request.expectedVersion(), SecurityUtils.userId(jwt))
        );
    }

    @GetMapping("/consent-requests/mine")
    public ResponseEntity<List<RecoveryDtos.ConsentRequestSummary>> listMyConsents(@AuthenticationPrincipal Jwt jwt) {
        UUID employeeId = SecurityUtils.employeeId(jwt)
                .orElseThrow(() -> ApiException.forbidden(
                        "FORBIDDEN", "Your account is not linked to an employee profile."));
        return ResponseEntity.ok(recoveryService.listMyConsents(employeeId));
    }

    @PostMapping("/consent-requests/{id}/respond")
    public ResponseEntity<RecoveryDtos.ConsentRequestSummary> respondToConsent(
            @PathVariable UUID id,
            @Valid @RequestBody RecoveryDtos.RespondConsentRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(recoveryService.respondToConsent(
                id,
                request,
                SecurityUtils.userId(jwt),
                SecurityUtils.employeeId(jwt).orElse(null),
                SecurityUtils.isManager(jwt)
        ));
    }

    @PostMapping("/absences/{id}/outcome")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<RecoveryDtos.OutcomeResponse> recordOutcome(
            @PathVariable UUID id,
            @Valid @RequestBody RecoveryDtos.RecordOutcomeRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(recoveryService.recordOutcome(id, request, SecurityUtils.userId(jwt)));
    }

    @GetMapping("/fairness/summary")
    public ResponseEntity<RecoveryDtos.FairnessSummaryResponse> fairnessSummary(
            @RequestParam(required = false) Integer days,
            @AuthenticationPrincipal Jwt jwt) {
        UUID selfFilter = null;
        if (!SecurityUtils.isManager(jwt)) {
            selfFilter = SecurityUtils.employeeId(jwt)
                    .orElseThrow(() -> ApiException.forbidden(
                            "FORBIDDEN", "Your account is not linked to an employee profile."));
        }
        return ResponseEntity.ok(fairnessService.summarize(days, selfFilter));
    }

    @GetMapping("/audit-logs")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<RecoveryDtos.PagedAuditLogsResponse> auditLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(auditQueryService.list(page, size));
    }
}
