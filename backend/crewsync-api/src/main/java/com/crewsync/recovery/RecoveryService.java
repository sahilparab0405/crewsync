package com.crewsync.recovery;

import com.crewsync.absence.Absence;
import com.crewsync.absence.AbsenceRepository;
import com.crewsync.absence.AbsenceStatus;
import com.crewsync.engine.api.CandidatePlan;
import com.crewsync.engine.api.ChangeType;
import com.crewsync.engine.api.PlanAction;
import com.crewsync.engine.api.RecoveryResult;
import com.crewsync.engine.api.RunStatus;
import com.crewsync.engine.constraint.ConstraintViolation;
import com.crewsync.engine.constraint.HardConstraintChecker;
import com.crewsync.engine.constraint.ViolationCode;
import com.crewsync.engine.explain.GapDiagnostics;
import com.crewsync.engine.planner.RecoveryPlanner;
import com.crewsync.engine.scoring.ScoreBreakdown;
import com.crewsync.scheduling.CoverageStatus;
import com.crewsync.scheduling.Shift;
import com.crewsync.scheduling.ShiftRepository;
import com.crewsync.scheduling.ShiftResponsibility;
import com.crewsync.scheduling.ShiftResponsibilityRepository;
import com.crewsync.scheduling.ShiftStatus;
import com.crewsync.seed.WorkloadLedger;
import com.crewsync.seed.WorkloadLedgerRepository;
import com.crewsync.settings.RestaurantSettings;
import com.crewsync.settings.RestaurantSettingsRepository;
import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditService;
import com.crewsync.auth.DemoProperties;
import com.crewsync.workforce.Employee;
import com.crewsync.workforce.EmployeeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class RecoveryService {

    private static final Set<AbsenceStatus> RUN_ELIGIBLE_ABSENCE_STATUSES =
            EnumSet.of(AbsenceStatus.OPEN, AbsenceStatus.OPTIONS_READY, AbsenceStatus.UNRESOLVABLE);

    private static final Set<PlanApprovalStatus> REJECTABLE_PLAN_STATUSES =
            EnumSet.of(PlanApprovalStatus.DRAFT, PlanApprovalStatus.SELECTED_FOR_CONSENT, PlanApprovalStatus.READY_FOR_APPROVAL);

    private final AbsenceRepository absenceRepository;
    private final ShiftRepository shiftRepository;
    private final ShiftResponsibilityRepository shiftResponsibilityRepository;
    private final EmployeeRepository employeeRepository;
    private final RestaurantSettingsRepository settingsRepository;
    private final RecoveryRunRepository recoveryRunRepository;
    private final RecoveryPlanRepository recoveryPlanRepository;
    private final RecoveryPlanChangeRepository recoveryPlanChangeRepository;
    private final ConsentRequestRepository consentRequestRepository;
    private final WorkloadLedgerRepository workloadLedgerRepository;
    private final SnapshotMapper snapshotMapper;
    private final RecoveryPlanner recoveryPlanner;
    private final HardConstraintChecker hardConstraintChecker;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final boolean demoReadOnly;

    public RecoveryService(AbsenceRepository absenceRepository,
                           ShiftRepository shiftRepository,
                           ShiftResponsibilityRepository shiftResponsibilityRepository,
                           EmployeeRepository employeeRepository,
                           RestaurantSettingsRepository settingsRepository,
                           RecoveryRunRepository recoveryRunRepository,
                           RecoveryPlanRepository recoveryPlanRepository,
                           RecoveryPlanChangeRepository recoveryPlanChangeRepository,
                           ConsentRequestRepository consentRequestRepository,
                           WorkloadLedgerRepository workloadLedgerRepository,
                           SnapshotMapper snapshotMapper,
                           RecoveryPlanner recoveryPlanner,
                           HardConstraintChecker hardConstraintChecker,
                           AuditService auditService,
                           ObjectMapper objectMapper,
                           Clock clock) {
        this(absenceRepository, shiftRepository, shiftResponsibilityRepository, employeeRepository,
                settingsRepository, recoveryRunRepository, recoveryPlanRepository, recoveryPlanChangeRepository,
                consentRequestRepository, workloadLedgerRepository, snapshotMapper, recoveryPlanner,
                hardConstraintChecker, auditService, objectMapper, clock, false);
    }

    @Autowired
    public RecoveryService(AbsenceRepository absenceRepository,
                           ShiftRepository shiftRepository,
                           ShiftResponsibilityRepository shiftResponsibilityRepository,
                           EmployeeRepository employeeRepository,
                           RestaurantSettingsRepository settingsRepository,
                           RecoveryRunRepository recoveryRunRepository,
                           RecoveryPlanRepository recoveryPlanRepository,
                           RecoveryPlanChangeRepository recoveryPlanChangeRepository,
                           ConsentRequestRepository consentRequestRepository,
                           WorkloadLedgerRepository workloadLedgerRepository,
                           SnapshotMapper snapshotMapper,
                           RecoveryPlanner recoveryPlanner,
                           HardConstraintChecker hardConstraintChecker,
                           AuditService auditService,
                           ObjectMapper objectMapper,
                           Clock clock,
                           DemoProperties demoProperties) {
        this(absenceRepository, shiftRepository, shiftResponsibilityRepository, employeeRepository,
                settingsRepository, recoveryRunRepository, recoveryPlanRepository, recoveryPlanChangeRepository,
                consentRequestRepository, workloadLedgerRepository, snapshotMapper, recoveryPlanner,
                hardConstraintChecker, auditService, objectMapper, clock,
                demoProperties != null && demoProperties.readOnly());
    }

    RecoveryService(AbsenceRepository absenceRepository,
                    ShiftRepository shiftRepository,
                    ShiftResponsibilityRepository shiftResponsibilityRepository,
                    EmployeeRepository employeeRepository,
                    RestaurantSettingsRepository settingsRepository,
                    RecoveryRunRepository recoveryRunRepository,
                    RecoveryPlanRepository recoveryPlanRepository,
                    RecoveryPlanChangeRepository recoveryPlanChangeRepository,
                    ConsentRequestRepository consentRequestRepository,
                    WorkloadLedgerRepository workloadLedgerRepository,
                    SnapshotMapper snapshotMapper,
                    RecoveryPlanner recoveryPlanner,
                    HardConstraintChecker hardConstraintChecker,
                    AuditService auditService,
                    ObjectMapper objectMapper,
                    Clock clock,
                    boolean demoReadOnly) {
        this.absenceRepository = absenceRepository;
        this.shiftRepository = shiftRepository;
        this.shiftResponsibilityRepository = shiftResponsibilityRepository;
        this.employeeRepository = employeeRepository;
        this.settingsRepository = settingsRepository;
        this.recoveryRunRepository = recoveryRunRepository;
        this.recoveryPlanRepository = recoveryPlanRepository;
        this.recoveryPlanChangeRepository = recoveryPlanChangeRepository;
        this.consentRequestRepository = consentRequestRepository;
        this.workloadLedgerRepository = workloadLedgerRepository;
        this.snapshotMapper = snapshotMapper;
        this.recoveryPlanner = recoveryPlanner;
        this.hardConstraintChecker = hardConstraintChecker;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.demoReadOnly = demoReadOnly;
    }

    @Transactional
    public RecoveryDtos.RecoveryRunResponse runRecovery(UUID absenceId, UUID actorUserId) {
        Absence absence = absenceRepository.findById(absenceId)
                .orElseThrow(() -> ApiException.notFound("Absence not found: " + absenceId));
        if (!RUN_ELIGIBLE_ABSENCE_STATUSES.contains(absence.getStatus())) {
            throw ApiException.businessRule(
                    "INVALID_ABSENCE_STATE",
                    "Recovery cannot run when absence status is " + absence.getStatus() + "."
            );
        }

        SnapshotMapper.MappedSnapshot mapped = snapshotMapper.buildForAbsence(absence);
        RecoveryResult result = recoveryPlanner.plan(mapped.snapshot());
        Instant now = Instant.now(clock);

        RecoveryDtos.DiagnosticsPayload diagnosticsPayload = toDiagnosticsPayload(result);
        String diagnosticsJson = objectMapper.writeValueAsString(diagnosticsPayload);

        RecoveryRun run = new RecoveryRun(
                UUID.randomUUID(),
                absence.getId(),
                actorUserId,
                result.status(),
                result.engineVersion(),
                (short) mapped.snapshot().policy().maxChainDepth(),
                result.evaluatedNodes(),
                Math.toIntExact(Math.max(0L, result.durationMs())),
                mapped.snapshotHash(),
                diagnosticsJson,
                now
        );
        recoveryRunRepository.saveAndFlush(run);

        List<RecoveryPlan> savedPlans = new ArrayList<>();
        List<RecoveryPlanChange> savedChanges = new ArrayList<>();
        for (CandidatePlan candidate : result.plans()) {
            UUID planId = UUID.randomUUID();
            RecoveryPlan plan = new RecoveryPlan(
                    planId,
                    run.getId(),
                    (short) candidate.rankOrder(),
                    candidate.planType(),
                    BigDecimal.valueOf(candidate.totalPenalty()).setScale(3, RoundingMode.HALF_UP),
                    candidate.overtimeMinutesAdded(),
                    (short) candidate.employeesAffectedCount(),
                    (short) candidate.changesCount(),
                    (short) 0,
                    PlanApprovalStatus.DRAFT,
                    truncate(candidate.badgeLabel(), 40),
                    candidate.explanationSummary(),
                    objectMapper.writeValueAsString(candidate.scoreBreakdown()),
                    mapped.snapshotHash(),
                    now
            );
            savedPlans.add(plan);

            for (PlanAction action : candidate.actions()) {
                savedChanges.add(new RecoveryPlanChange(
                        UUID.randomUUID(),
                        planId,
                        (short) action.stepOrder(),
                        action.changeType(),
                        action.shiftId(),
                        action.shiftResponsibilityId(),
                        action.fromEmployeeId(),
                        action.toEmployeeId(),
                        action.deltaMinutes(),
                        truncate(action.impactReason(), 300)
                ));
            }
        }

        if (!savedPlans.isEmpty()) {
            recoveryPlanRepository.saveAllAndFlush(savedPlans);
        }
        if (!savedChanges.isEmpty()) {
            recoveryPlanChangeRepository.saveAllAndFlush(savedChanges);
        }

        AbsenceStatus nextStatus = result.status() == RunStatus.FEASIBLE_PLANS_FOUND
                ? AbsenceStatus.OPTIONS_READY
                : AbsenceStatus.UNRESOLVABLE;
        absence.transitionTo(nextStatus, now);
        absenceRepository.saveAndFlush(absence);

        auditService.record(actorUserId, "RECOVERY_RUN_COMPLETED", "RECOVERY_RUN", run.getId(),
                null, Map.of(
                        "absenceId", absence.getId(),
                        "status", result.status().name(),
                        "plansCount", savedPlans.size(),
                        "truncatedBySafetyGuard", result.truncatedBySafetyGuard(),
                        "provenInfeasible", result.isProvenInfeasible()
                ));

        return toRunResponse(run, savedPlans, savedChanges, diagnosticsPayload);
    }

    @Transactional(readOnly = true)
    public RecoveryDtos.RecoveryRunResponse getRun(UUID runId) {
        RecoveryRun run = recoveryRunRepository.findById(runId)
                .orElseThrow(() -> ApiException.notFound("Recovery run not found: " + runId));
        List<RecoveryPlan> plans = recoveryPlanRepository.findByRecoveryRunIdOrderByRankOrderAsc(runId);
        List<UUID> planIds = plans.stream().map(RecoveryPlan::getId).toList();
        List<RecoveryPlanChange> changes = planIds.isEmpty()
                ? List.of()
                : recoveryPlanChangeRepository.findByPlanIdInOrderByPlanIdAscStepOrderAsc(planIds);
        RecoveryDtos.DiagnosticsPayload diagnostics = readDiagnostics(run.getDiagnosticsJson());
        return toRunResponse(run, plans, changes, diagnostics);
    }

    @Transactional
    public RecoveryDtos.SelectPlanResponse selectPlan(UUID planId, UUID actorUserId) {
        RecoveryPlan plan = recoveryPlanRepository.findByIdForUpdate(planId)
                .orElseThrow(() -> ApiException.notFound("Recovery plan not found: " + planId));
        if (plan.getApprovalStatus() != PlanApprovalStatus.DRAFT) {
            throw ApiException.conflict(
                    "PLAN_NOT_SELECTABLE",
                    "Only DRAFT plans can be selected for consent (current status: " + plan.getApprovalStatus() + ")."
            );
        }

        RecoveryRun run = recoveryRunRepository.findById(plan.getRecoveryRunId())
                .orElseThrow(() -> ApiException.notFound("Recovery run not found: " + plan.getRecoveryRunId()));
        Absence absence = absenceRepository.findById(run.getAbsenceId())
                .orElseThrow(() -> ApiException.notFound("Absence not found: " + run.getAbsenceId()));
        if (absence.getStatus() != AbsenceStatus.OPTIONS_READY) {
            throw ApiException.businessRule(
                    "INVALID_ABSENCE_STATE",
                    "Plan can only be selected when absence status is OPTIONS_READY (current: " + absence.getStatus() + ")."
            );
        }

        SnapshotMapper.MappedSnapshot current = snapshotMapper.buildForAbsence(absence);
        if (!current.snapshotHash().equals(plan.getBaseScheduleSnapshotHash())) {
            throw ApiException.conflict(
                    "STALE_SCHEDULE",
                    "Schedule or policies changed after this recovery run. Re-run recovery analysis before selecting a plan."
            );
        }

        List<RecoveryPlanChange> changes = recoveryPlanChangeRepository.findByPlanIdOrderByStepOrderAsc(plan.getId());
        if (changes.isEmpty()) {
            throw ApiException.businessRule("EMPTY_PLAN", "Selected plan contains no recovery actions.");
        }

        // Deduplicate affected employees: exactly 1 atomic consent request per (plan_id, employee_id)
        Map<UUID, List<RecoveryPlanChange>> changesByEmployee = new LinkedHashMap<>();
        for (RecoveryPlanChange c : changes) {
            if (c.getToEmployeeId() != null) {
                changesByEmployee.computeIfAbsent(c.getToEmployeeId(), ignored -> new ArrayList<>()).add(c);
            }
        }

        RestaurantSettings settings = current.settings();
        Instant now = Instant.now(clock);
        Instant expiresAt = now.plus(Duration.ofMinutes(settings.getConsentTimeoutMinutes()));

        Map<UUID, String> empNames = employeeNamesForChanges(changes);
        List<ConsentRequest> createdConsents = new ArrayList<>();
        for (Map.Entry<UUID, List<RecoveryPlanChange>> entry : changesByEmployee.entrySet()) {
            UUID empId = entry.getKey();
            String prompt = buildPromptSummary(entry.getValue());
            createdConsents.add(new ConsentRequest(
                    UUID.randomUUID(),
                    plan.getId(),
                    empId,
                    ConsentStatus.PENDING,
                    prompt,
                    now,
                    expiresAt
            ));
        }

        try {
            consentRequestRepository.saveAllAndFlush(createdConsents);
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict(
                    "CONSENT_ALREADY_REQUESTED",
                    "Consent requests already exist for this plan."
            );
        }

        plan.transitionTo(PlanApprovalStatus.SELECTED_FOR_CONSENT, now);
        recoveryPlanRepository.saveAndFlush(plan);
        absence.transitionTo(AbsenceStatus.AWAITING_CONSENT, now);
        absenceRepository.saveAndFlush(absence);

        auditService.record(actorUserId, "RECOVERY_PLAN_SELECTED", "RECOVERY_PLAN", plan.getId(),
                Map.of("approvalStatus", "DRAFT"),
                Map.of("approvalStatus", plan.getApprovalStatus().name(), "consentCount", createdConsents.size()));

        List<RecoveryDtos.ConsentRequestSummary> summaries = createdConsents.stream()
                .map(c -> toConsentSummary(c, changesByEmployee.getOrDefault(c.getEmployeeId(), List.of()), empNames))
                .toList();

        return new RecoveryDtos.SelectPlanResponse(
                plan.getId(), plan.getApprovalStatus(), absence.getStatus(), plan.getVersion(), summaries
        );
    }

    @Transactional
    public RecoveryDtos.RejectPlanResponse rejectPlan(UUID planId, UUID actorUserId) {
        RecoveryPlan plan = recoveryPlanRepository.findByIdForUpdate(planId)
                .orElseThrow(() -> ApiException.notFound("Recovery plan not found: " + planId));
        if (!REJECTABLE_PLAN_STATUSES.contains(plan.getApprovalStatus())) {
            throw ApiException.conflict(
                    "PLAN_NOT_REJECTABLE",
                    "Plan cannot be rejected from status " + plan.getApprovalStatus() + "."
            );
        }

        RecoveryRun run = recoveryRunRepository.findById(plan.getRecoveryRunId())
                .orElseThrow(() -> ApiException.notFound("Recovery run not found: " + plan.getRecoveryRunId()));
        Absence absence = absenceRepository.findById(run.getAbsenceId())
                .orElseThrow(() -> ApiException.notFound("Absence not found: " + run.getAbsenceId()));

        PlanApprovalStatus prevPlanStatus = plan.getApprovalStatus();
        Instant now = Instant.now(clock);
        int cancelledCount = 0;

        List<ConsentRequest> consents = consentRequestRepository.findByPlanIdOrderByRequestedAtAscEmployeeIdAsc(plan.getId());
        for (ConsentRequest c : consents) {
            if (c.getStatus() == ConsentStatus.PENDING || c.getStatus() == ConsentStatus.ACCEPTED) {
                c.cancel();
                cancelledCount++;
            }
        }
        if (cancelledCount > 0) {
            consentRequestRepository.saveAllAndFlush(consents);
        }

        plan.transitionTo(PlanApprovalStatus.REJECTED, now);
        recoveryPlanRepository.saveAndFlush(plan);

        if (absence.getStatus() == AbsenceStatus.AWAITING_CONSENT
                || absence.getStatus() == AbsenceStatus.READY_FOR_APPROVAL) {
            absence.transitionTo(AbsenceStatus.OPTIONS_READY, now);
            absenceRepository.saveAndFlush(absence);
        }

        auditService.record(actorUserId, "RECOVERY_PLAN_REJECTED", "RECOVERY_PLAN", plan.getId(),
                Map.of("approvalStatus", prevPlanStatus.name()),
                Map.of("approvalStatus", PlanApprovalStatus.REJECTED.name(), "cancelledConsents", cancelledCount));

        return new RecoveryDtos.RejectPlanResponse(
                plan.getId(), absence.getId(), plan.getApprovalStatus(), absence.getStatus(), cancelledCount
        );
    }

    @Transactional(noRollbackFor = ApiException.class)
    public RecoveryDtos.CommitPlanResponse commitPlan(UUID planId, int expectedVersion, UUID actorUserId) {
        // Strict lock order: restaurant_settings (1) -> recovery_plan -> shifts ORDER BY id
        settingsRepository.findSingletonForUpdate()
                .orElseThrow(() -> ApiException.notFound("Restaurant settings have not been initialized."));

        // 1. Pessimistic lock on recovery plan serializes concurrent commit attempts
        RecoveryPlan plan = recoveryPlanRepository.findByIdForUpdate(planId)
                .orElseThrow(() -> ApiException.notFound("Recovery plan not found: " + planId));

        if (plan.getApprovalStatus() == PlanApprovalStatus.APPROVED_COMMITTED) {
            throw ApiException.conflict("PLAN_ALREADY_COMMITTED", "This recovery plan has already been committed.");
        }
        if (plan.getVersion() != expectedVersion) {
            throw ApiException.conflict(
                    "OPTIMISTIC_LOCK_CONFLICT",
                    "Plan was modified concurrently. Expected version " + expectedVersion
                            + " but current version is " + plan.getVersion() + "."
            );
        }
        if (plan.getApprovalStatus() != PlanApprovalStatus.READY_FOR_APPROVAL) {
            throw ApiException.businessRule(
                    "CONSENT_NOT_READY",
                    "Plan must be in READY_FOR_APPROVAL status before commit (current: " + plan.getApprovalStatus() + ")."
            );
        }

        RecoveryRun run = recoveryRunRepository.findById(plan.getRecoveryRunId())
                .orElseThrow(() -> ApiException.notFound("Recovery run not found: " + plan.getRecoveryRunId()));
        Absence absence = absenceRepository.findById(run.getAbsenceId())
                .orElseThrow(() -> ApiException.notFound("Absence not found: " + run.getAbsenceId()));
        if (absence.getStatus() != AbsenceStatus.READY_FOR_APPROVAL) {
            throw ApiException.businessRule(
                    "INVALID_ABSENCE_STATE",
                    "Absence must be in READY_FOR_APPROVAL status before commit (current: " + absence.getStatus() + ")."
            );
        }

        Instant now = Instant.now(clock);

        // 2. Verify every required employee consent request is ACCEPTED and not expired
        List<ConsentRequest> consents = consentRequestRepository.findByPlanIdOrderByRequestedAtAscEmployeeIdAsc(plan.getId());
        if (consents.isEmpty()) {
            throw ApiException.businessRule("CONSENT_NOT_READY", "No consent requests exist for this plan.");
        }
        boolean anyExpired = false;
        for (ConsentRequest c : consents) {
            if (c.getStatus() == ConsentStatus.PENDING && !c.getExpiresAt().isAfter(now)) {
                c.expire();
                consentRequestRepository.saveAndFlush(c);
                anyExpired = true;
            }
            if (c.getStatus() == ConsentStatus.DECLINED) {
                throw ApiException.businessRule("CONSENT_NOT_READY", "A required employee declined this recovery plan.");
            }
            if (c.getStatus() == ConsentStatus.EXPIRED) {
                anyExpired = true;
            }
        }
        if (anyExpired) {
            throw ApiException.businessRule("CONSENT_EXPIRED", "One or more required consent requests have expired.");
        }
        if (consents.stream().anyMatch(c -> c.getStatus() != ConsentStatus.ACCEPTED)) {
            throw ApiException.businessRule("CONSENT_NOT_READY", "All required employee consents must be ACCEPTED before commit.");
        }

        List<RecoveryPlanChange> changes = recoveryPlanChangeRepository.findByPlanIdOrderByStepOrderAsc(plan.getId());
        if (changes.isEmpty()) {
            throw ApiException.businessRule("EMPTY_PLAN", "Recovery plan contains no changes to commit.");
        }

        // 3. Acquire pessimistic shift locks strictly sorted by UUID ascending (deadlock prevention)
        Set<UUID> affectedShiftIds = new LinkedHashSet<>();
        affectedShiftIds.add(absence.getShiftId());
        for (RecoveryPlanChange c : changes) {
            affectedShiftIds.add(c.getShiftId());
        }
        List<UUID> sortedShiftIds = affectedShiftIds.stream().sorted().toList();
        List<Shift> lockedShifts = shiftRepository.findByIdInOrderByIdAscForUpdate(sortedShiftIds);
        if (lockedShifts.size() != sortedShiftIds.size()) {
            throw ApiException.conflict("STALE_SCHEDULE", "One or more target shifts no longer exist.");
        }
        Map<UUID, Shift> lockedShiftMap = lockedShifts.stream()
                .collect(Collectors.toMap(Shift::getId, s -> s));

        // 4. Rebuild fresh snapshot under lock and compare canonical SHA-256 hash
        SnapshotMapper.MappedSnapshot fresh = snapshotMapper.buildForAbsence(absence);
        if (!fresh.snapshotHash().equals(plan.getBaseScheduleSnapshotHash())) {
            throw ApiException.conflict(
                    "STALE_SCHEDULE",
                    "Schedule, availability, skills, or rules changed since this plan was generated. Re-run recovery analysis."
            );
        }

        // 5. Revalidate H1–H6 hard constraints via pure-Java engine
        List<PlanAction> actions = changes.stream()
                .map(c -> new PlanAction(
                        c.getStepOrder(),
                        c.getChangeType(),
                        c.getShiftId(),
                        c.getShiftResponsibilityId(),
                        c.getFromEmployeeId(),
                        c.getToEmployeeId(),
                        c.getDeltaMinutes(),
                        c.getImpactReason()
                ))
                .toList();
        List<ConstraintViolation> violations = hardConstraintChecker.validatePlan(fresh.snapshot(), actions);
        if (!violations.isEmpty()) {
            throw ApiException.businessRule(
                    "CONSTRAINT_VIOLATION",
                    "Plan failed commit-time hard constraint validation: " + violations.get(0).message()
            );
        }

        // 6. Atomic commit: apply shifts, duties, ledger, plan approval, sibling superseding, absence resolution, audit
        List<ShiftResponsibility> affectedDuties = shiftResponsibilityRepository.findByShiftIdIn(sortedShiftIds);
        Map<UUID, List<ShiftResponsibility>> dutiesByShift = new HashMap<>();
        Map<UUID, ShiftResponsibility> dutyById = new HashMap<>();
        for (ShiftResponsibility d : affectedDuties) {
            dutiesByShift.computeIfAbsent(d.getShiftId(), ignored -> new ArrayList<>()).add(d);
            dutyById.put(d.getId(), d);
        }

        record PendingShiftAssignment(Shift shift, UUID toEmployeeId, ShiftStatus targetStatus) {}

        Set<UUID> modifiedShiftIds = new LinkedHashSet<>();
        List<WorkloadLedger> ledgerEntries = new ArrayList<>();
        List<PendingShiftAssignment> pendingShiftAssignments = new ArrayList<>();
        for (RecoveryPlanChange change : changes) {
            Shift shift = lockedShiftMap.get(change.getShiftId());
            if (change.getChangeType() == ChangeType.ASSIGN_SHIFT
                    || change.getChangeType() == ChangeType.REASSIGN_SHIFT) {
                ShiftStatus targetStatus = shift.getId().equals(absence.getShiftId())
                        ? ShiftStatus.RECOVERED
                        : ShiftStatus.SCHEDULED;
                pendingShiftAssignments.add(new PendingShiftAssignment(shift, change.getToEmployeeId(), targetStatus));
                modifiedShiftIds.add(shift.getId());
                for (ShiftResponsibility d : dutiesByShift.getOrDefault(shift.getId(), List.of())) {
                    d.updateAssignment(change.getToEmployeeId(), CoverageStatus.REASSIGNED);
                }
            } else if (change.getChangeType() == ChangeType.REASSIGN_RESPONSIBILITY) {
                ShiftResponsibility duty = dutyById.get(change.getShiftResponsibilityId());
                if (duty == null) {
                    throw ApiException.conflict("STALE_SCHEDULE", "Target shift responsibility no longer exists.");
                }
                duty.updateAssignment(change.getToEmployeeId(), CoverageStatus.REASSIGNED);
                modifiedShiftIds.add(shift.getId());
            }

            if (change.getDeltaMinutes() != 0 && change.getToEmployeeId() != null) {
                ledgerEntries.add(new WorkloadLedger(
                        UUID.randomUUID(),
                        change.getToEmployeeId(),
                        shift.getShiftDate(),
                        shift.getId(),
                        "COMMITTED_RECOVERY",
                        change.getDeltaMinutes(),
                        plan.getId(),
                        now
                ));
            }
        }

        // Phase 1: detach reassigned shifts and flush so PostgreSQL's immediate excl_shift_no_overlap
        // constraint does not reject mid-transaction cascade swaps (assigned_employee_id IS NULL is excluded).
        List<Shift> shiftsToDetach = pendingShiftAssignments.stream()
                .map(PendingShiftAssignment::shift)
                .filter(s -> s.getAssignedEmployeeId() != null)
                .toList();
        if (!shiftsToDetach.isEmpty()) {
            for (Shift shift : shiftsToDetach) {
                shift.reassignTo(null, shift.getStatus(), now);
            }
            shiftRepository.saveAllAndFlush(shiftsToDetach);
        }

        // Phase 2: apply final employee assignments and target statuses, then flush.
        for (PendingShiftAssignment pending : pendingShiftAssignments) {
            pending.shift().reassignTo(pending.toEmployeeId(), pending.targetStatus(), now);
        }

        // If duty rebalance covered every duty on the absent shift, mark it RECOVERED
        Shift absentShift = lockedShiftMap.get(absence.getShiftId());
        List<ShiftResponsibility> absentDuties = dutiesByShift.getOrDefault(absentShift.getId(), List.of());
        if (!absentDuties.isEmpty()
                && absentDuties.stream().allMatch(d -> d.getCoverageStatus() != CoverageStatus.UNCOVERED)
                && absentShift.getStatus() == ShiftStatus.DISRUPTED) {
            absentShift.reassignTo(absentShift.getAssignedEmployeeId(), ShiftStatus.RECOVERED, now);
            modifiedShiftIds.add(absentShift.getId());
        }

        shiftRepository.saveAllAndFlush(lockedShifts);
        if (!affectedDuties.isEmpty()) {
            shiftResponsibilityRepository.saveAllAndFlush(affectedDuties);
        }
        if (!ledgerEntries.isEmpty()) {
            workloadLedgerRepository.saveAllAndFlush(ledgerEntries);
        }

        plan.approveAndCommit(actorUserId, now);
        recoveryPlanRepository.saveAndFlush(plan);

        // Supersede all remaining DRAFT plans across runs for this absence
        List<UUID> runIds = recoveryRunRepository.findByAbsenceIdOrderByCreatedAtDesc(absence.getId()).stream()
                .map(RecoveryRun::getId)
                .toList();
        List<RecoveryPlan> otherPlans = recoveryPlanRepository.findByRecoveryRunIdIn(runIds).stream()
                .filter(p -> !p.getId().equals(plan.getId()) && p.getApprovalStatus() == PlanApprovalStatus.DRAFT)
                .toList();
        for (RecoveryPlan other : otherPlans) {
            other.transitionTo(PlanApprovalStatus.SUPERSEDED, now);
        }
        if (!otherPlans.isEmpty()) {
            recoveryPlanRepository.saveAllAndFlush(otherPlans);
        }

        absence.resolve(plan.getId(), now);
        absenceRepository.saveAndFlush(absence);

        auditService.record(actorUserId, "RECOVERY_PLAN_COMMITTED", "RECOVERY_PLAN", plan.getId(),
                Map.of("approvalStatus", PlanApprovalStatus.READY_FOR_APPROVAL.name(), "snapshotHash", plan.getBaseScheduleSnapshotHash()),
                Map.of(
                        "approvalStatus", PlanApprovalStatus.APPROVED_COMMITTED.name(),
                        "absenceId", absence.getId(),
                        "shiftsUpdated", modifiedShiftIds.size(),
                        "ledgerEntriesCreated", ledgerEntries.size(),
                        "supersededPlans", otherPlans.size()
                ));

        return new RecoveryDtos.CommitPlanResponse(
                plan.getId(),
                absence.getId(),
                plan.getApprovalStatus(),
                absence.getStatus(),
                plan.getApprovedByUserId(),
                plan.getApprovedAt(),
                plan.getVersion(),
                modifiedShiftIds.size(),
                ledgerEntries.size()
        );
    }

    @Transactional(noRollbackFor = ApiException.class)
    public List<RecoveryDtos.ConsentRequestSummary> listMyConsents(UUID employeeId) {
        List<ConsentRequest> requests = consentRequestRepository.findByEmployeeIdOrderByRequestedAtDesc(employeeId);
        if (requests.isEmpty()) {
            return List.of();
        }
        if (!demoReadOnly) {
            Instant now = Instant.now(clock);
            List<ConsentRequest> expired = new ArrayList<>();
            for (ConsentRequest c : requests) {
                if (c.getStatus() == ConsentStatus.PENDING && !c.getExpiresAt().isAfter(now)) {
                    c.expire();
                    expired.add(c);
                }
            }
            if (!expired.isEmpty()) {
                consentRequestRepository.saveAllAndFlush(expired);
            }
        }

        Set<UUID> planIds = requests.stream().map(ConsentRequest::getPlanId).collect(Collectors.toSet());
        List<RecoveryPlanChange> allChanges = recoveryPlanChangeRepository.findByPlanIdInOrderByPlanIdAscStepOrderAsc(planIds);
        Map<UUID, String> empNames = employeeNamesForChanges(allChanges);

        Map<UUID, List<RecoveryPlanChange>> changesByPlan = allChanges.stream()
                .collect(Collectors.groupingBy(RecoveryPlanChange::getPlanId));

        return requests.stream()
                .map(c -> {
                    List<RecoveryPlanChange> ownChanges = changesByPlan.getOrDefault(c.getPlanId(), List.of()).stream()
                            .filter(ch -> c.getEmployeeId().equals(ch.getToEmployeeId()))
                            .toList();
                    return toConsentSummary(c, ownChanges, empNames);
                })
                .toList();
    }

    @Transactional(noRollbackFor = ApiException.class)
    public RecoveryDtos.ConsentRequestSummary respondToConsent(UUID consentId,
                                                               RecoveryDtos.RespondConsentRequest request,
                                                               UUID callerUserId,
                                                               UUID callerEmployeeId,
                                                               boolean callerIsManager) {
        if (request.decision() != ConsentStatus.ACCEPTED && request.decision() != ConsentStatus.DECLINED) {
            throw ApiException.businessRule(
                    "INVALID_CONSENT_DECISION",
                    "Decision must be ACCEPTED or DECLINED."
            );
        }

        // Managers cannot impersonate employee consent
        if (callerIsManager) {
            throw ApiException.forbidden(
                    "FORBIDDEN",
                    "Managers cannot submit consent responses on behalf of employees."
            );
        }
        if (callerEmployeeId == null) {
            throw ApiException.forbidden("FORBIDDEN", "Your account is not linked to an employee profile.");
        }

        ConsentRequest consent = consentRequestRepository.findByIdForUpdate(consentId)
                .orElseThrow(() -> ApiException.notFound("Consent request not found: " + consentId));

        if (!callerEmployeeId.equals(consent.getEmployeeId())) {
            throw ApiException.forbidden("FORBIDDEN", "You may only respond to your own consent requests.");
        }
        if (consent.getStatus() != ConsentStatus.PENDING) {
            throw ApiException.conflict(
                    "CONSENT_ALREADY_RESPONDED",
                    "Consent request is already in terminal status " + consent.getStatus() + "."
            );
        }

        Instant now = Instant.now(clock);
        if (!consent.getExpiresAt().isAfter(now)) {
            consent.expire();
            consentRequestRepository.saveAndFlush(consent);
            throw ApiException.businessRule("CONSENT_EXPIRED", "This consent request has expired.");
        }

        // Lock parent plan to serialize simultaneous responses from multiple employees
        RecoveryPlan plan = recoveryPlanRepository.findByIdForUpdate(consent.getPlanId())
                .orElseThrow(() -> ApiException.notFound("Recovery plan not found: " + consent.getPlanId()));
        if (plan.getApprovalStatus() != PlanApprovalStatus.SELECTED_FOR_CONSENT) {
            throw ApiException.conflict(
                    "PLAN_NOT_AWAITING_CONSENT",
                    "Plan is no longer awaiting consent (current status: " + plan.getApprovalStatus() + ")."
            );
        }

        RecoveryRun run = recoveryRunRepository.findById(plan.getRecoveryRunId())
                .orElseThrow(() -> ApiException.notFound("Recovery run not found: " + plan.getRecoveryRunId()));
        Absence absence = absenceRepository.findById(run.getAbsenceId())
                .orElseThrow(() -> ApiException.notFound("Absence not found: " + run.getAbsenceId()));

        String note = request.note() == null ? null : request.note().trim();
        consent.respond(request.decision(), note, now);
        consentRequestRepository.saveAndFlush(consent);

        List<ConsentRequest> allPlanConsents = consentRequestRepository
                .findByPlanIdOrderByRequestedAtAscEmployeeIdAsc(plan.getId());

        if (request.decision() == ConsentStatus.DECLINED) {
            for (ConsentRequest sibling : allPlanConsents) {
                if (!sibling.getId().equals(consent.getId()) && sibling.getStatus() == ConsentStatus.PENDING) {
                    sibling.cancel();
                }
            }
            consentRequestRepository.saveAllAndFlush(allPlanConsents);
            plan.transitionTo(PlanApprovalStatus.REJECTED, now);
            recoveryPlanRepository.saveAndFlush(plan);
            absence.transitionTo(AbsenceStatus.OPTIONS_READY, now);
            absenceRepository.saveAndFlush(absence);
        } else {
            boolean allAccepted = allPlanConsents.stream().allMatch(c -> c.getStatus() == ConsentStatus.ACCEPTED);
            if (allAccepted) {
                plan.transitionTo(PlanApprovalStatus.READY_FOR_APPROVAL, now);
                recoveryPlanRepository.saveAndFlush(plan);
                absence.transitionTo(AbsenceStatus.READY_FOR_APPROVAL, now);
                absenceRepository.saveAndFlush(absence);
            }
        }

        auditService.record(callerUserId, "CONSENT_" + request.decision().name(), "CONSENT_REQUEST", consent.getId(),
                Map.of("status", ConsentStatus.PENDING.name()),
                Map.of("status", consent.getStatus().name(), "planId", plan.getId(), "planStatus", plan.getApprovalStatus().name()));

        List<RecoveryPlanChange> ownChanges = recoveryPlanChangeRepository.findByPlanIdOrderByStepOrderAsc(plan.getId())
                .stream()
                .filter(ch -> consent.getEmployeeId().equals(ch.getToEmployeeId()))
                .toList();
        return toConsentSummary(consent, ownChanges, employeeNamesForChanges(ownChanges));
    }

    @Transactional
    public RecoveryDtos.OutcomeResponse recordOutcome(UUID absenceId,
                                                      RecoveryDtos.RecordOutcomeRequest request,
                                                      UUID actorUserId) {
        Absence absence = absenceRepository.findById(absenceId)
                .orElseThrow(() -> ApiException.notFound("Absence not found: " + absenceId));
        if (absence.getStatus() != AbsenceStatus.RESOLVED) {
            throw ApiException.businessRule(
                    "INVALID_ABSENCE_STATE",
                    "Post-shift outcome can only be recorded for RESOLVED absences (current: " + absence.getStatus() + ")."
            );
        }
        Instant now = Instant.now(clock);
        String notes = request.outcomeNotes() == null ? null : request.outcomeNotes().trim();
        absence.recordOutcome(request.outcomeStatus(), notes, now);
        absenceRepository.saveAndFlush(absence);

        auditService.record(actorUserId, "ABSENCE_OUTCOME_RECORDED", "ABSENCE", absence.getId(),
                null, Map.of("outcomeStatus", request.outcomeStatus().name()));

        return new RecoveryDtos.OutcomeResponse(
                absence.getId(), absence.getStatus(), absence.getOutcomeStatus(), absence.getOutcomeNotes(), absence.getUpdatedAt()
        );
    }

    private RecoveryDtos.DiagnosticsPayload toDiagnosticsPayload(RecoveryResult result) {
        List<RecoveryDtos.GapDiagnosticsDto> gaps = new ArrayList<>();
        for (GapDiagnostics gap : result.diagnostics().gaps()) {
            Map<String, Integer> counts = new LinkedHashMap<>();
            gap.rejectionCounts().entrySet().stream()
                    .sorted(Comparator.comparing(e -> e.getKey().name()))
                    .forEach(e -> counts.put(e.getKey().name(), e.getValue()));
            gaps.add(new RecoveryDtos.GapDiagnosticsDto(
                    gap.shiftId(), gap.candidatesEvaluated(), counts, gap.suggestedActions()
            ));
        }
        return new RecoveryDtos.DiagnosticsPayload(gaps, result.truncatedBySafetyGuard(), result.isProvenInfeasible());
    }

    private RecoveryDtos.DiagnosticsPayload readDiagnostics(String json) {
        if (json == null || json.isBlank()) {
            return new RecoveryDtos.DiagnosticsPayload(List.of(), false, false);
        }
        return objectMapper.readValue(json, RecoveryDtos.DiagnosticsPayload.class);
    }

    private RecoveryDtos.RecoveryRunResponse toRunResponse(RecoveryRun run,
                                                           List<RecoveryPlan> plans,
                                                           List<RecoveryPlanChange> allChanges,
                                                           RecoveryDtos.DiagnosticsPayload diagnostics) {
        Map<UUID, String> empNames = employeeNamesForChanges(allChanges);
        Map<UUID, List<RecoveryPlanChange>> changesByPlan = allChanges.stream()
                .collect(Collectors.groupingBy(RecoveryPlanChange::getPlanId));

        List<RecoveryDtos.RecoveryPlanResponse> planDtos = plans.stream()
                .sorted(Comparator.comparingInt(RecoveryPlan::getRankOrder))
                .map(p -> {
                    ScoreBreakdown breakdown = objectMapper.readValue(p.getScoreBreakdownJson(), ScoreBreakdown.class);
                    List<RecoveryDtos.PlanChangeResponse> changeDtos = changesByPlan
                            .getOrDefault(p.getId(), List.of()).stream()
                            .sorted(Comparator.comparingInt(RecoveryPlanChange::getStepOrder))
                            .map(c -> toChangeResponse(c, empNames))
                            .toList();
                    return new RecoveryDtos.RecoveryPlanResponse(
                            p.getId(),
                            p.getRankOrder(),
                            p.getPlanType(),
                            p.getTotalPenalty(),
                            breakdown,
                            p.getOvertimeMinutesAdded(),
                            p.getEmployeesAffectedCount(),
                            p.getChangesCount(),
                            p.getUncoveredDutiesCount(),
                            p.getApprovalStatus(),
                            p.getBadgeLabel(),
                            p.getExplanationSummary(),
                            p.getBaseScheduleSnapshotHash(),
                            p.getApprovedByUserId(),
                            p.getApprovedAt(),
                            p.getVersion(),
                            changeDtos
                    );
                })
                .toList();

        return new RecoveryDtos.RecoveryRunResponse(
                run.getId(),
                run.getAbsenceId(),
                run.getStatus(),
                run.getEngineVersion(),
                run.getMaxChainDepth(),
                run.getEvaluatedNodes(),
                run.getDurationMs(),
                run.getBaseScheduleSnapshotHash(),
                run.getCreatedAt(),
                planDtos,
                diagnostics
        );
    }

    private Map<UUID, String> employeeNamesForChanges(List<RecoveryPlanChange> changes) {
        Set<UUID> empIds = new LinkedHashSet<>();
        for (RecoveryPlanChange c : changes) {
            if (c.getFromEmployeeId() != null) empIds.add(c.getFromEmployeeId());
            if (c.getToEmployeeId() != null) empIds.add(c.getToEmployeeId());
        }
        if (empIds.isEmpty()) {
            return Map.of();
        }
        return employeeRepository.findAllById(empIds).stream()
                .collect(Collectors.toMap(Employee::getId, Employee::getFullName));
    }

    private static RecoveryDtos.PlanChangeResponse toChangeResponse(RecoveryPlanChange c, Map<UUID, String> empNames) {
        return new RecoveryDtos.PlanChangeResponse(
                c.getId(),
                c.getStepOrder(),
                c.getChangeType(),
                c.getShiftId(),
                c.getShiftResponsibilityId(),
                c.getFromEmployeeId(),
                c.getFromEmployeeId() == null ? null : empNames.get(c.getFromEmployeeId()),
                c.getToEmployeeId(),
                c.getToEmployeeId() == null ? null : empNames.get(c.getToEmployeeId()),
                c.getDeltaMinutes(),
                c.getImpactReason()
        );
    }

    private static RecoveryDtos.ConsentRequestSummary toConsentSummary(ConsentRequest c,
                                                                       List<RecoveryPlanChange> ownChanges,
                                                                       Map<UUID, String> empNames) {
        List<RecoveryDtos.PlanChangeResponse> changeDtos = ownChanges.stream()
                .sorted(Comparator.comparingInt(RecoveryPlanChange::getStepOrder))
                .map(ch -> toChangeResponse(ch, empNames))
                .toList();
        return new RecoveryDtos.ConsentRequestSummary(
                c.getId(),
                c.getPlanId(),
                c.getEmployeeId(),
                empNames.get(c.getEmployeeId()),
                c.getStatus(),
                c.getPromptSummary(),
                c.getEmployeeNote(),
                c.getRequestedAt(),
                c.getExpiresAt(),
                c.getRespondedAt(),
                c.getVersion(),
                changeDtos
        );
    }

    private static String buildPromptSummary(List<RecoveryPlanChange> changes) {
        String joined = changes.stream()
                .sorted(Comparator.comparingInt(RecoveryPlanChange::getStepOrder))
                .map(RecoveryPlanChange::getImpactReason)
                .collect(Collectors.joining(" "));
        return truncate("Proposed schedule recovery change (" + changes.size() + " step(s)): " + joined, 500);
    }

    private static String truncate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxLen ? text : text.substring(0, maxLen);
    }
}
