package com.crewsync.recovery;

import com.crewsync.absence.AbsenceStatus;
import com.crewsync.absence.OutcomeStatus;
import com.crewsync.engine.api.ChangeType;
import com.crewsync.engine.api.PlanType;
import com.crewsync.engine.api.RunStatus;
import com.crewsync.engine.scoring.ScoreBreakdown;
import com.crewsync.workforce.Department;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class RecoveryDtos {

    private RecoveryDtos() {}

    public record PlanChangeResponse(
            UUID id,
            int stepOrder,
            ChangeType changeType,
            UUID shiftId,
            UUID shiftResponsibilityId,
            UUID fromEmployeeId,
            String fromEmployeeName,
            UUID toEmployeeId,
            String toEmployeeName,
            int deltaMinutes,
            String impactReason
    ) {}

    public record RecoveryPlanResponse(
            UUID planId,
            int rankOrder,
            PlanType planType,
            BigDecimal totalPenalty,
            ScoreBreakdown scoreBreakdown,
            int overtimeMinutesAdded,
            int employeesAffectedCount,
            int changesCount,
            int uncoveredDutiesCount,
            PlanApprovalStatus approvalStatus,
            String badgeLabel,
            String explanationSummary,
            String baseScheduleSnapshotHash,
            UUID approvedByUserId,
            Instant approvedAt,
            int version,
            List<PlanChangeResponse> changes
    ) {}

    public record GapDiagnosticsDto(
            UUID shiftId,
            int candidatesEvaluated,
            Map<String, Integer> rejectionCounts,
            List<String> suggestedActions
    ) {}

    public record DiagnosticsPayload(
            List<GapDiagnosticsDto> gaps,
            boolean truncatedBySafetyGuard,
            boolean provenInfeasible
    ) {}

    public record RecoveryRunResponse(
            UUID runId,
            UUID absenceId,
            RunStatus status,
            String engineVersion,
            int maxChainDepth,
            int evaluatedNodes,
            int durationMs,
            String baseScheduleSnapshotHash,
            Instant createdAt,
            List<RecoveryPlanResponse> plans,
            DiagnosticsPayload diagnostics
    ) {}

    public record SelectPlanResponse(
            UUID planId,
            PlanApprovalStatus approvalStatus,
            AbsenceStatus absenceStatus,
            int version,
            List<ConsentRequestSummary> consentRequests
    ) {}

    public record CommitPlanRequest(
            @NotNull @Min(0) Integer expectedVersion
    ) {}

    public record CommitPlanResponse(
            UUID planId,
            UUID absenceId,
            PlanApprovalStatus approvalStatus,
            AbsenceStatus absenceStatus,
            UUID approvedByUserId,
            Instant approvedAt,
            int version,
            int shiftsUpdated,
            int ledgerEntriesCreated
    ) {}

    public record RejectPlanResponse(
            UUID planId,
            UUID absenceId,
            PlanApprovalStatus approvalStatus,
            AbsenceStatus absenceStatus,
            int cancelledConsentRequests
    ) {}

    public record ConsentRequestSummary(
            UUID id,
            UUID planId,
            UUID employeeId,
            String employeeName,
            ConsentStatus status,
            String promptSummary,
            String employeeNote,
            Instant requestedAt,
            Instant expiresAt,
            Instant respondedAt,
            int version,
            List<PlanChangeResponse> affectedChanges
    ) {}

    public record RespondConsentRequest(
            @NotNull ConsentStatus decision,
            @Size(max = 400) String note
    ) {}

    public record RecordOutcomeRequest(
            @NotNull OutcomeStatus outcomeStatus,
            @Size(max = 400) String outcomeNotes
    ) {}

    public record OutcomeResponse(
            UUID absenceId,
            AbsenceStatus status,
            OutcomeStatus outcomeStatus,
            String outcomeNotes,
            Instant updatedAt
    ) {}

    public record EmployeeFairnessItem(
            UUID employeeId,
            String employeeCode,
            String fullName,
            Department department,
            int targetWeeklyMinutes,
            int scheduledWeekMinutes,
            int recentExtraMinutes,
            double burdenIndex
    ) {}

    public record FairnessSummaryResponse(
            int lookbackDays,
            LocalDate weekStart,
            LocalDate weekEnd,
            List<EmployeeFairnessItem> employees
    ) {}

    public record AuditLogResponse(
            UUID id,
            UUID actorUserId,
            String action,
            String entityType,
            UUID entityId,
            String beforeJson,
            String afterJson,
            String correlationId,
            Instant createdAt
    ) {}

    public record PagedAuditLogsResponse(
            List<AuditLogResponse> content,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {}
}
