package com.crewsync.recovery;

import com.crewsync.absence.Absence;
import com.crewsync.absence.AbsenceRepository;
import com.crewsync.absence.AbsenceStatus;
import com.crewsync.absence.OutcomeStatus;
import com.crewsync.auth.User;
import com.crewsync.auth.UserRepository;
import com.crewsync.engine.api.PlanType;
import com.crewsync.engine.api.RecoveryResult;
import com.crewsync.engine.api.RunStatus;
import com.crewsync.engine.constraint.HardConstraintChecker;
import com.crewsync.engine.explain.Diagnostics;
import com.crewsync.engine.explain.ExplanationBuilder;
import com.crewsync.engine.explain.GapDiagnostics;
import com.crewsync.engine.fairness.FairnessCalculator;
import com.crewsync.engine.fairness.FairnessConfig;
import com.crewsync.engine.planner.BoundedChainRepairPlanner;
import com.crewsync.engine.planner.RecoveryPlanner;
import com.crewsync.engine.scoring.SoftScorer;
import com.crewsync.engine.scoring.SoftWeights;
import com.crewsync.scheduling.CoverageStatus;
import com.crewsync.scheduling.Shift;
import com.crewsync.scheduling.ShiftRepository;
import com.crewsync.scheduling.ShiftResponsibility;
import com.crewsync.scheduling.ShiftResponsibilityRepository;
import com.crewsync.scheduling.ShiftStatus;
import com.crewsync.seed.HarbourHearthDemoSeeder;
import com.crewsync.seed.WorkloadLedger;
import com.crewsync.seed.WorkloadLedgerRepository;
import com.crewsync.settings.RestaurantSettings;
import com.crewsync.settings.RestaurantSettingsRepository;
import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditLog;
import com.crewsync.shared.AuditLogRepository;
import com.crewsync.shared.AuditService;
import com.crewsync.workforce.Employee;
import com.crewsync.workforce.EmployeeAvailability;
import com.crewsync.workforce.EmployeeAvailabilityRepository;
import com.crewsync.workforce.EmployeeRepository;
import com.crewsync.workforce.EmployeeSkill;
import com.crewsync.workforce.EmployeeSkillRepository;
import com.crewsync.workforce.Responsibility;
import com.crewsync.workforce.ResponsibilityRepository;
import com.crewsync.workforce.Skill;
import com.crewsync.workforce.SkillRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import static com.crewsync.seed.HarbourHearthDemoSeeder.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecoveryWorkflowServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-21T08:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    private Map<Short, RestaurantSettings> settingsStore;
    private Map<UUID, Skill> skillStore;
    private Map<UUID, Responsibility> respStore;
    private Map<UUID, Employee> empStore;
    private Map<EmployeeSkill.EmployeeSkillId, EmployeeSkill> empSkillStore;
    private Map<UUID, EmployeeAvailability> availStore;
    private Map<UUID, Shift> shiftStore;
    private Map<UUID, ShiftResponsibility> dutyStore;
    private Map<UUID, User> userStore;
    private Map<UUID, WorkloadLedger> ledgerStore;
    private Map<UUID, Absence> absenceStore;
    private Map<UUID, RecoveryRun> runStore;
    private Map<UUID, RecoveryPlan> planStore;
    private Map<UUID, RecoveryPlanChange> changeStore;
    private Map<UUID, ConsentRequest> consentStore;
    private Map<UUID, AuditLog> auditStore;

    private RecoveryService recoveryService;
    private FairnessService fairnessService;
    private UUID managerUserId;
    private SnapshotMapper snapshotMapper;

    @BeforeEach
    void setUp() {
        settingsStore = new LinkedHashMap<>();
        skillStore = new LinkedHashMap<>();
        respStore = new LinkedHashMap<>();
        empStore = new LinkedHashMap<>();
        empSkillStore = new LinkedHashMap<>();
        availStore = new LinkedHashMap<>();
        shiftStore = new LinkedHashMap<>();
        dutyStore = new LinkedHashMap<>();
        userStore = new LinkedHashMap<>();
        ledgerStore = new LinkedHashMap<>();
        absenceStore = new LinkedHashMap<>();
        runStore = new LinkedHashMap<>();
        planStore = new LinkedHashMap<>();
        changeStore = new LinkedHashMap<>();
        consentStore = new LinkedHashMap<>();
        auditStore = new LinkedHashMap<>();

        RestaurantSettingsRepository settingsRepo = repo(RestaurantSettingsRepository.class, settingsStore, RestaurantSettings::getId);
        SkillRepository skillRepo = repo(SkillRepository.class, skillStore, Skill::getId);
        ResponsibilityRepository respRepo = repo(ResponsibilityRepository.class, respStore, Responsibility::getId);
        EmployeeRepository empRepo = repo(EmployeeRepository.class, empStore, Employee::getId);
        EmployeeSkillRepository empSkillRepo = repo(EmployeeSkillRepository.class, empSkillStore, EmployeeSkill::getId);
        EmployeeAvailabilityRepository availRepo = repo(EmployeeAvailabilityRepository.class, availStore, EmployeeAvailability::getId);
        ShiftRepository shiftRepo = repo(ShiftRepository.class, shiftStore, Shift::getId);
        ShiftResponsibilityRepository dutyRepo = repo(ShiftResponsibilityRepository.class, dutyStore, ShiftResponsibility::getId);
        UserRepository userRepo = repo(UserRepository.class, userStore, User::getId);
        WorkloadLedgerRepository ledgerRepo = repo(WorkloadLedgerRepository.class, ledgerStore, WorkloadLedger::getId);
        AbsenceRepository absenceRepo = repo(AbsenceRepository.class, absenceStore, Absence::getId);
        RecoveryRunRepository runRepo = repo(RecoveryRunRepository.class, runStore, RecoveryRun::getId);
        RecoveryPlanRepository planRepo = repo(RecoveryPlanRepository.class, planStore, RecoveryPlan::getId);
        RecoveryPlanChangeRepository changeRepo = repo(RecoveryPlanChangeRepository.class, changeStore, RecoveryPlanChange::getId);
        ConsentRequestRepository consentRepo = repo(ConsentRequestRepository.class, consentStore, ConsentRequest::getId);
        AuditLogRepository auditRepo = repo(AuditLogRepository.class, auditStore, AuditLog::getId);

        new HarbourHearthDemoSeeder(settingsRepo, skillRepo, respRepo, empRepo, empSkillRepo, availRepo,
                shiftRepo, dutyRepo, userRepo, ledgerRepo, new BCryptPasswordEncoder(4)).seed("DemoPass!2026");

        managerUserId = id("user:manager@harbourhearth.demo");
        ObjectMapper objectMapper = new ObjectMapper();
        AuditService auditService = new AuditService(auditRepo, objectMapper);
        HardConstraintChecker checker = new HardConstraintChecker();
        FairnessCalculator fairness = new FairnessCalculator(FairnessConfig.defaults());
        SoftScorer scorer = new SoftScorer(SoftWeights.defaults(), fairness);
        RecoveryPlanner planner = new BoundedChainRepairPlanner(checker, scorer, new ExplanationBuilder());

        snapshotMapper = new SnapshotMapper(settingsRepo, empRepo, empSkillRepo, availRepo, shiftRepo, dutyRepo, respRepo, ledgerRepo);
        recoveryService = new RecoveryService(
                absenceRepo, shiftRepo, dutyRepo, empRepo, settingsRepo, runRepo, planRepo, changeRepo,
                consentRepo, ledgerRepo, snapshotMapper, planner, checker, auditService, objectMapper, FIXED_CLOCK
        );
        fairnessService = new FairnessService(settingsRepo, empRepo, shiftRepo, ledgerRepo, fairness, FIXED_CLOCK);
    }

    @Test
    void fullCascadeLifecycleFromRunToConsentToAtomicCommitAndOutcome() {
        UUID s2Id = id("shift:S2-GRILL-FRI");
        UUID vikramId = id("emp:EMP-K01");
        Absence abs = reportAbsence(s2Id, vikramId);

        // 1. Run recovery
        RecoveryDtos.RecoveryRunResponse run = recoveryService.runRecovery(abs.getId(), managerUserId);
        assertThat(run.status()).isEqualTo(RunStatus.FEASIBLE_PLANS_FOUND);
        assertThat(run.plans()).hasSize(3);
        assertThat(run.plans().get(0).planType()).isEqualTo(PlanType.TWO_STEP_CASCADE);
        assertThat(abs.getStatus()).isEqualTo(AbsenceStatus.OPTIONS_READY);

        // 2. Select Rank #1 cascade plan -> exactly 1 consent request per affected employee (2 total)
        RecoveryDtos.RecoveryPlanResponse topPlan = run.plans().get(0);
        RecoveryDtos.SelectPlanResponse selected = recoveryService.selectPlan(topPlan.planId(), managerUserId);
        assertThat(selected.consentRequests()).hasSize(2);
        assertThat(abs.getStatus()).isEqualTo(AbsenceStatus.AWAITING_CONSENT);

        UUID firstConsentId = selected.consentRequests().get(0).id();
        UUID firstEmpId = selected.consentRequests().get(0).employeeId();
        UUID secondConsentId = selected.consentRequests().get(1).id();
        UUID secondEmpId = selected.consentRequests().get(1).employeeId();

        // Horizontal ownership: Employee B cannot respond to Employee A's consent
        assertThatThrownBy(() -> recoveryService.respondToConsent(
                firstConsentId, new RecoveryDtos.RespondConsentRequest(ConsentStatus.ACCEPTED, "hack"),
                UUID.randomUUID(), secondEmpId, false))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

        // Manager cannot impersonate employee consent
        assertThatThrownBy(() -> recoveryService.respondToConsent(
                firstConsentId, new RecoveryDtos.RespondConsentRequest(ConsentStatus.ACCEPTED, "impersonate"),
                managerUserId, firstEmpId, true))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

        // First accepts -> still AWAITING_CONSENT, commit MUST be blocked
        recoveryService.respondToConsent(firstConsentId,
                new RecoveryDtos.RespondConsentRequest(ConsentStatus.ACCEPTED, "OK"),
                UUID.randomUUID(), firstEmpId, false);
        assertThatThrownBy(() -> recoveryService.commitPlan(topPlan.planId(), 0, managerUserId))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("CONSENT_NOT_READY");

        // Second accepts -> READY_FOR_APPROVAL
        recoveryService.respondToConsent(secondConsentId,
                new RecoveryDtos.RespondConsentRequest(ConsentStatus.ACCEPTED, "Happy to cover"),
                UUID.randomUUID(), secondEmpId, false);
        assertThat(abs.getStatus()).isEqualTo(AbsenceStatus.READY_FOR_APPROVAL);

        // 3. Atomic commit
        int ledgerBefore = ledgerStore.size();
        RecoveryDtos.CommitPlanResponse committed = recoveryService.commitPlan(topPlan.planId(), 0, managerUserId);
        assertThat(committed.approvalStatus()).isEqualTo(PlanApprovalStatus.APPROVED_COMMITTED);
        assertThat(committed.absenceStatus()).isEqualTo(AbsenceStatus.RESOLVED);
        assertThat(shiftStore.get(s2Id).getStatus()).isEqualTo(ShiftStatus.RECOVERED);
        assertThat(shiftStore.get(s2Id).getAssignedEmployeeId()).isEqualTo(id("emp:EMP-B02")); // Rohan moved to Grill
        assertThat(ledgerStore.size()).isEqualTo(ledgerBefore + 1); // Only backfill (+360m) gets a ledger entry; Rohan delta=0

        // Sibling draft plans superseded
        long superseded = planStore.values().stream()
                .filter(p -> p.getApprovalStatus() == PlanApprovalStatus.SUPERSEDED).count();
        assertThat(superseded).isEqualTo(2);

        // Repeated commit blocked with 409 PLAN_ALREADY_COMMITTED (zero duplicate ledger rows)
        assertThatThrownBy(() -> recoveryService.commitPlan(topPlan.planId(), 0, managerUserId))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("PLAN_ALREADY_COMMITTED");
                });
        assertThat(ledgerStore.size()).isEqualTo(ledgerBefore + 1);

        // 4. Record outcome
        RecoveryDtos.OutcomeResponse outcome = recoveryService.recordOutcome(
                abs.getId(), new RecoveryDtos.RecordOutcomeRequest(OutcomeStatus.WORKED, "Smooth shift"), managerUserId);
        assertThat(outcome.outcomeStatus()).isEqualTo(OutcomeStatus.WORKED);
        assertThat(auditStore.size()).isGreaterThanOrEqualTo(5);
    }

    @Test
    void infeasibleAndTruncatedSearchesPersistHonestly() {
        // Real Scenario 3: certified Bar Lead overnight -> proven INFEASIBLE
        Absence s3Abs = reportAbsence(id("shift:S3-BAR-LEAD-SAT"), id("emp:EMP-B01"));
        RecoveryDtos.RecoveryRunResponse inf = recoveryService.runRecovery(s3Abs.getId(), managerUserId);
        assertThat(inf.status()).isEqualTo(RunStatus.INFEASIBLE);
        assertThat(inf.plans()).isEmpty();
        assertThat(inf.diagnostics().provenInfeasible()).isTrue();
        assertThat(inf.diagnostics().truncatedBySafetyGuard()).isFalse();
        assertThat(s3Abs.getStatus()).isEqualTo(AbsenceStatus.UNRESOLVABLE);

        // Truncated safety guard search MUST NOT be labelled proven infeasible
        RecoveryPlanner truncatedPlanner = snap -> new RecoveryResult(
                RunStatus.INFEASIBLE, RecoveryResult.ENGINE_VERSION, List.of(),
                new Diagnostics(List.of(new GapDiagnostics(snap.absentShiftId(), 1, Map.of(), List.of("Search truncated")))),
                1, 1001, true
        );
        RecoveryService truncService = new RecoveryService(
                repo(AbsenceRepository.class, absenceStore, Absence::getId),
                repo(ShiftRepository.class, shiftStore, Shift::getId),
                repo(ShiftResponsibilityRepository.class, dutyStore, ShiftResponsibility::getId),
                repo(EmployeeRepository.class, empStore, Employee::getId),
                repo(RestaurantSettingsRepository.class, settingsStore, RestaurantSettings::getId),
                repo(RecoveryRunRepository.class, runStore, RecoveryRun::getId),
                repo(RecoveryPlanRepository.class, planStore, RecoveryPlan::getId),
                repo(RecoveryPlanChangeRepository.class, changeStore, RecoveryPlanChange::getId),
                repo(ConsentRequestRepository.class, consentStore, ConsentRequest::getId),
                repo(WorkloadLedgerRepository.class, ledgerStore, WorkloadLedger::getId),
                snapshotMapper, truncatedPlanner, new HardConstraintChecker(),
                new AuditService(repo(AuditLogRepository.class, auditStore, AuditLog::getId), new ObjectMapper()),
                new ObjectMapper(), FIXED_CLOCK
        );
        Absence s1Abs = reportAbsence(id("shift:S1-FOH-TUE"), id("emp:EMP-F01"));
        RecoveryDtos.RecoveryRunResponse truncRun = truncService.runRecovery(s1Abs.getId(), managerUserId);
        assertThat(truncRun.status()).isEqualTo(RunStatus.INFEASIBLE);
        assertThat(truncRun.diagnostics().truncatedBySafetyGuard()).isTrue();
        assertThat(truncRun.diagnostics().provenInfeasible()).isFalse();
    }

    @Test
    void declineAndStaleSchedulePreventCommit() {
        Absence abs = reportAbsence(id("shift:S2-GRILL-FRI"), id("emp:EMP-K01"));
        RecoveryDtos.RecoveryRunResponse run = recoveryService.runRecovery(abs.getId(), managerUserId);
        RecoveryDtos.RecoveryPlanResponse plan1 = run.plans().get(0);
        RecoveryDtos.SelectPlanResponse sel = recoveryService.selectPlan(plan1.planId(), managerUserId);

        // First employee declines -> sibling cancelled, plan REJECTED, absence back to OPTIONS_READY
        recoveryService.respondToConsent(sel.consentRequests().get(0).id(),
                new RecoveryDtos.RespondConsentRequest(ConsentStatus.DECLINED, "Cannot make it"),
                UUID.randomUUID(), sel.consentRequests().get(0).employeeId(), false);
        assertThat(planStore.get(plan1.planId()).getApprovalStatus()).isEqualTo(PlanApprovalStatus.REJECTED);
        assertThat(consentStore.get(sel.consentRequests().get(1).id()).getStatus()).isEqualTo(ConsentStatus.CANCELLED);
        assertThat(abs.getStatus()).isEqualTo(AbsenceStatus.OPTIONS_READY);

        // Now select the DIRECT_REPLACEMENT plan (Maya direct) and accept, then mutate a shift to simulate stale schedule -> 409 STALE_SCHEDULE
        RecoveryDtos.RecoveryPlanResponse plan2 = run.plans().stream()
                .filter(p -> p.planType() == PlanType.DIRECT_REPLACEMENT)
                .findFirst()
                .orElseThrow();
        RecoveryDtos.SelectPlanResponse sel2 = recoveryService.selectPlan(plan2.planId(), managerUserId);
        for (RecoveryDtos.ConsentRequestSummary cr : sel2.consentRequests()) {
            recoveryService.respondToConsent(cr.id(),
                    new RecoveryDtos.RespondConsentRequest(ConsentStatus.ACCEPTED, "I can cover"),
                    UUID.randomUUID(), cr.employeeId(), false);
        }
        assertThat(abs.getStatus()).isEqualTo(AbsenceStatus.READY_FOR_APPROVAL);

        // Modify a shift in the schedule window
        Shift otherShift = shiftStore.get(id("shift:K-KABIR-WED"));
        otherShift.reassignTo(id("emp:EMP-K04"), ShiftStatus.SCHEDULED, FIXED_NOW.plusSeconds(60));

        assertThatThrownBy(() -> recoveryService.commitPlan(plan2.planId(), 0, managerUserId))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("STALE_SCHEDULE");
                });
    }

    @Test
    void duplicateEmployeeChangesCreateSingleConsentAndExpiredConsentBlocksCommit() {
        Absence abs = reportAbsence(id("shift:S1-FOH-TUE"), id("emp:EMP-F01"));
        UUID shiftId = abs.getShiftId();
        UUID targetEmp = id("emp:EMP-F02"); // Dev Kulkarni
        UUID runId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();

        SnapshotMapper.MappedSnapshot mapped = snapshotMapper.buildForAbsence(abs);
        RecoveryRun run = new RecoveryRun(runId, abs.getId(), managerUserId, RunStatus.FEASIBLE_PLANS_FOUND,
                "1.0.0", (short) 2, 1, 1, mapped.snapshotHash(), "{\"gaps\":[]}", FIXED_NOW);
        RecoveryPlan plan = new RecoveryPlan(planId, runId, (short) 1, PlanType.DUTY_REBALANCE,
                java.math.BigDecimal.TEN, 0, (short) 1, (short) 2, (short) 0,
                PlanApprovalStatus.DRAFT, "Shared", "Two duties to Dev",
                "{\"overtimePenalty\":0,\"perturbationPenalty\":0,\"fairnessPenalty\":10}", mapped.snapshotHash(), FIXED_NOW);
        // Two separate actions referencing the SAME toEmployeeId -> MUST produce exactly 1 consent_request!
        RecoveryPlanChange c1 = new RecoveryPlanChange(UUID.randomUUID(), planId, (short) 1,
                com.crewsync.engine.api.ChangeType.REASSIGN_RESPONSIBILITY, shiftId, UUID.randomUUID(),
                abs.getEmployeeId(), targetEmp, 0, "Duty 1");
        RecoveryPlanChange c2 = new RecoveryPlanChange(UUID.randomUUID(), planId, (short) 2,
                com.crewsync.engine.api.ChangeType.REASSIGN_RESPONSIBILITY, shiftId, UUID.randomUUID(),
                abs.getEmployeeId(), targetEmp, 0, "Duty 2");

        runStore.put(runId, run);
        planStore.put(planId, plan);
        changeStore.put(c1.getId(), c1);
        changeStore.put(c2.getId(), c2);
        abs.transitionTo(AbsenceStatus.OPTIONS_READY, FIXED_NOW);

        RecoveryDtos.SelectPlanResponse selected = recoveryService.selectPlan(planId, managerUserId);
        assertThat(selected.consentRequests()).hasSize(1);
        assertThat(selected.consentRequests().get(0).employeeId()).isEqualTo(targetEmp);
        assertThat(selected.consentRequests().get(0).affectedChanges()).hasSize(2);

        // Expire the consent request by advancing clock past expiresAt
        UUID consentId = selected.consentRequests().get(0).id();
        ConsentRequest stored = consentStore.get(consentId);
        stored.expire();

        // Attempting to respond to an already-EXPIRED consent fails 409 CONSENT_ALREADY_RESPONDED
        assertThatThrownBy(() -> recoveryService.respondToConsent(consentId,
                new RecoveryDtos.RespondConsentRequest(ConsentStatus.ACCEPTED, "late"),
                UUID.randomUUID(), targetEmp, false))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("CONSENT_ALREADY_RESPONDED");

        // Fresh clock past expiresAt on a PENDING consent -> lazily marks EXPIRED and throws 422 CONSENT_EXPIRED
        Clock lateClock = Clock.fixed(stored.getExpiresAt().plusSeconds(60), ZoneOffset.UTC);
        ConsentRequest pendingLate = new ConsentRequest(UUID.randomUUID(), planId, id("emp:EMP-F03"),
                ConsentStatus.PENDING, "Late?", FIXED_NOW, stored.getExpiresAt());
        consentStore.put(pendingLate.getId(), pendingLate);
        RecoveryService lateService = new RecoveryService(
                repo(AbsenceRepository.class, absenceStore, Absence::getId),
                repo(ShiftRepository.class, shiftStore, Shift::getId),
                repo(ShiftResponsibilityRepository.class, dutyStore, ShiftResponsibility::getId),
                repo(EmployeeRepository.class, empStore, Employee::getId),
                repo(RestaurantSettingsRepository.class, settingsStore, RestaurantSettings::getId),
                repo(RecoveryRunRepository.class, runStore, RecoveryRun::getId),
                repo(RecoveryPlanRepository.class, planStore, RecoveryPlan::getId),
                repo(RecoveryPlanChangeRepository.class, changeStore, RecoveryPlanChange::getId),
                repo(ConsentRequestRepository.class, consentStore, ConsentRequest::getId),
                repo(WorkloadLedgerRepository.class, ledgerStore, WorkloadLedger::getId),
                snapshotMapper, new BoundedChainRepairPlanner(), new HardConstraintChecker(),
                new AuditService(repo(AuditLogRepository.class, auditStore, AuditLog::getId), new ObjectMapper()),
                new ObjectMapper(), lateClock
        );
        assertThatThrownBy(() -> lateService.respondToConsent(pendingLate.getId(),
                new RecoveryDtos.RespondConsentRequest(ConsentStatus.ACCEPTED, "late"),
                UUID.randomUUID(), id("emp:EMP-F03"), false))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("CONSENT_EXPIRED");
        assertThat(consentStore.get(pendingLate.getId()).getStatus()).isEqualTo(ConsentStatus.EXPIRED);
    }

    @Test
    void commitRevalidationBlocksHardConstraintViolation() {
        Absence abs = reportAbsence(id("shift:S3-BAR-LEAD-SAT"), id("emp:EMP-B01"));
        UUID shiftId = abs.getShiftId();
        UUID expiredRohan = id("emp:EMP-B02"); // EXPIRED alcohol cert!
        UUID runId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();

        SnapshotMapper.MappedSnapshot mapped = snapshotMapper.buildForAbsence(abs);
        RecoveryRun run = new RecoveryRun(runId, abs.getId(), managerUserId, RunStatus.FEASIBLE_PLANS_FOUND,
                "1.0.0", (short) 2, 1, 1, mapped.snapshotHash(), "{\"gaps\":[]}", FIXED_NOW);
        RecoveryPlan plan = new RecoveryPlan(planId, runId, (short) 1, PlanType.DIRECT_REPLACEMENT,
                java.math.BigDecimal.ONE, 0, (short) 1, (short) 1, (short) 0,
                PlanApprovalStatus.READY_FOR_APPROVAL, "Invalid", "Invalid expired cert",
                "{\"overtimePenalty\":0,\"perturbationPenalty\":0,\"fairnessPenalty\":1}", mapped.snapshotHash(), FIXED_NOW);
        RecoveryPlanChange badChange = new RecoveryPlanChange(UUID.randomUUID(), planId, (short) 1,
                com.crewsync.engine.api.ChangeType.ASSIGN_SHIFT, shiftId, null,
                abs.getEmployeeId(), expiredRohan, 360, "Assign expired cert holder");
        ConsentRequest accepted = new ConsentRequest(UUID.randomUUID(), planId, expiredRohan,
                ConsentStatus.ACCEPTED, "OK", FIXED_NOW, FIXED_NOW.plusSeconds(3600));

        runStore.put(runId, run);
        planStore.put(planId, plan);
        changeStore.put(badChange.getId(), badChange);
        consentStore.put(accepted.getId(), accepted);
        abs.transitionTo(AbsenceStatus.READY_FOR_APPROVAL, FIXED_NOW);

        int ledgerBefore = ledgerStore.size();
        assertThatThrownBy(() -> recoveryService.commitPlan(planId, 0, managerUserId))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(api.getCode()).isEqualTo("CONSTRAINT_VIOLATION");
                });
        // Zero mutations occurred
        assertThat(shiftStore.get(shiftId).getAssignedEmployeeId()).isEqualTo(id("emp:EMP-B01"));
        assertThat(ledgerStore.size()).isEqualTo(ledgerBefore);
        assertThat(planStore.get(planId).getApprovalStatus()).isEqualTo(PlanApprovalStatus.READY_FOR_APPROVAL);
    }

    @Test
    void fairnessSummarySeparatesScheduledHoursFromHistoricalLedger() {
        RecoveryDtos.FairnessSummaryResponse summary = fairnessService.summarize(14, id("emp:EMP-K02"));
        assertThat(summary.employees()).hasSize(1);
        RecoveryDtos.EmployeeFairnessItem maya = summary.employees().get(0);
        assertThat(maya.scheduledWeekMinutes()).isEqualTo(2280); // 38h
        assertThat(maya.recentExtraMinutes()).isEqualTo(480);    // 8h ledger strictly prior
        assertThat(maya.burdenIndex()).isEqualTo(0.73);          // 0.60*(2280/2400) + 0.40*(480/1200) = 0.73
    }

    @Test
    @SuppressWarnings("unchecked")
    void twoStepCascadeCommitFlushesDetachBeforeFinalAssignmentUnderImmediateOverlapConstraint() {
        record FlushEntry(UUID shiftId, UUID employeeId, ShiftStatus status) {}
        List<List<FlushEntry>> flushes = new ArrayList<>();

        ShiftRepository baseShiftRepo = repo(ShiftRepository.class, shiftStore, Shift::getId);
        ShiftRepository recordingShiftRepo = (ShiftRepository) Proxy.newProxyInstance(
                ShiftRepository.class.getClassLoader(),
                new Class<?>[]{ShiftRepository.class},
                (proxy, method, args) -> {
                    if ("saveAllAndFlush".equals(method.getName())) {
                        List<Shift> batch = new ArrayList<>();
                        for (Shift s : (Iterable<Shift>) args[0]) {
                            batch.add(s);
                        }
                        List<FlushEntry> snap = new ArrayList<>();
                        for (Shift s : batch) {
                            // Simulate PostgreSQL immediate excl_shift_no_overlap check per row update
                            if (s.getAssignedEmployeeId() != null && s.getStatus() != ShiftStatus.CANCELLED) {
                                for (Shift other : shiftStore.values()) {
                                    if (!other.getId().equals(s.getId())
                                            && other.getStatus() != ShiftStatus.CANCELLED
                                            && s.getAssignedEmployeeId().equals(other.getAssignedEmployeeId())
                                            && s.getStartAt().isBefore(other.getEndAt())
                                            && other.getStartAt().isBefore(s.getEndAt())) {
                                        throw new IllegalStateException("Simulated excl_shift_no_overlap violation on shift " + s.getId());
                                    }
                                }
                            }
                            shiftStore.put(s.getId(), s);
                            snap.add(new FlushEntry(s.getId(), s.getAssignedEmployeeId(), s.getStatus()));
                        }
                        flushes.add(snap);
                        return batch;
                    }
                    return method.invoke(baseShiftRepo, args);
                }
        );

        RestaurantSettingsRepository settingsRepo = repo(RestaurantSettingsRepository.class, settingsStore, RestaurantSettings::getId);
        ResponsibilityRepository respRepo = repo(ResponsibilityRepository.class, respStore, Responsibility::getId);
        EmployeeRepository empRepo = repo(EmployeeRepository.class, empStore, Employee::getId);
        EmployeeSkillRepository empSkillRepo = repo(EmployeeSkillRepository.class, empSkillStore, EmployeeSkill::getId);
        EmployeeAvailabilityRepository availRepo = repo(EmployeeAvailabilityRepository.class, availStore, EmployeeAvailability::getId);
        ShiftResponsibilityRepository dutyRepo = repo(ShiftResponsibilityRepository.class, dutyStore, ShiftResponsibility::getId);
        WorkloadLedgerRepository ledgerRepo = repo(WorkloadLedgerRepository.class, ledgerStore, WorkloadLedger::getId);
        AbsenceRepository absenceRepo = repo(AbsenceRepository.class, absenceStore, Absence::getId);
        RecoveryRunRepository runRepo = repo(RecoveryRunRepository.class, runStore, RecoveryRun::getId);
        RecoveryPlanRepository planRepo = repo(RecoveryPlanRepository.class, planStore, RecoveryPlan::getId);
        RecoveryPlanChangeRepository changeRepo = repo(RecoveryPlanChangeRepository.class, changeStore, RecoveryPlanChange::getId);
        ConsentRequestRepository consentRepo = repo(ConsentRequestRepository.class, consentStore, ConsentRequest::getId);
        AuditLogRepository auditRepo = repo(AuditLogRepository.class, auditStore, AuditLog::getId);

        ObjectMapper objectMapper = new ObjectMapper();
        AuditService auditService = new AuditService(auditRepo, objectMapper);
        HardConstraintChecker checker = new HardConstraintChecker();
        FairnessCalculator fairness = new FairnessCalculator(FairnessConfig.defaults());
        SoftScorer scorer = new SoftScorer(SoftWeights.defaults(), fairness);
        RecoveryPlanner planner = new BoundedChainRepairPlanner(checker, scorer, new ExplanationBuilder());
        SnapshotMapper mapper = new SnapshotMapper(settingsRepo, empRepo, empSkillRepo, availRepo, recordingShiftRepo, dutyRepo, respRepo, ledgerRepo);
        RecoveryService service = new RecoveryService(
                absenceRepo, recordingShiftRepo, dutyRepo, empRepo, settingsRepo, runRepo, planRepo, changeRepo,
                consentRepo, ledgerRepo, mapper, planner, checker, auditService, objectMapper, FIXED_CLOCK
        );

        UUID grillShiftId = id("shift:S2-GRILL-FRI");
        UUID barShiftId = id("shift:S2-BAR-FRI");
        Absence abs = reportAbsence(grillShiftId, id("emp:EMP-K01"));

        RecoveryDtos.RecoveryRunResponse run = service.runRecovery(abs.getId(), managerUserId);
        RecoveryDtos.RecoveryPlanResponse cascade = run.plans().stream()
                .filter(p -> p.planType() == PlanType.TWO_STEP_CASCADE)
                .findFirst().orElseThrow();
        UUID backfillEmpId = cascade.changes().get(1).toEmployeeId();

        RecoveryDtos.SelectPlanResponse selected = service.selectPlan(cascade.planId(), managerUserId);
        for (RecoveryDtos.ConsentRequestSummary c : selected.consentRequests()) {
            service.respondToConsent(c.id(), new RecoveryDtos.RespondConsentRequest(ConsentStatus.ACCEPTED, "OK"),
                    UUID.randomUUID(), c.employeeId(), false);
        }

        flushes.clear();
        RecoveryDtos.CommitPlanResponse committed = service.commitPlan(cascade.planId(), 0, managerUserId);
        assertThat(committed.approvalStatus()).isEqualTo(PlanApprovalStatus.APPROVED_COMMITTED);
        assertThat(committed.absenceStatus()).isEqualTo(AbsenceStatus.RESOLVED);

        assertThat(flushes).hasSize(2);

        // Phase 1: both shifts detached (assigned_employee_id = null) with original statuses preserved
        assertThat(flushes.get(0)).containsExactlyInAnyOrder(
                new FlushEntry(grillShiftId, null, ShiftStatus.DISRUPTED),
                new FlushEntry(barShiftId, null, ShiftStatus.SCHEDULED)
        );

        // Phase 2: final assignments and target statuses flushed cleanly
        assertThat(flushes.get(1)).containsExactlyInAnyOrder(
                new FlushEntry(grillShiftId, id("emp:EMP-B02"), ShiftStatus.RECOVERED),
                new FlushEntry(barShiftId, backfillEmpId, ShiftStatus.SCHEDULED)
        );
    }

    @Test
    void listMyConsentsDoesNotPersistLazyExpiryWhenDemoReadOnlyEnabled() {
        UUID empId = id("emp:EMP-B02");
        UUID planId = UUID.randomUUID();
        ConsentRequest overdue = new ConsentRequest(
                UUID.randomUUID(),
                planId,
                empId,
                ConsentStatus.PENDING,
                "Overdue test request",
                FIXED_NOW.minusSeconds(7200),
                FIXED_NOW.minusSeconds(60)
        );
        consentStore.put(overdue.getId(), overdue);

        List<String> saveCalls = new ArrayList<>();
        ConsentRequestRepository trackingConsentRepo = (ConsentRequestRepository) Proxy.newProxyInstance(
                ConsentRequestRepository.class.getClassLoader(),
                new Class<?>[]{ConsentRequestRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findByEmployeeIdOrderByRequestedAtDesc" -> List.of(overdue);
                    case "saveAllAndFlush", "save", "saveAndFlush" -> {
                        saveCalls.add(method.getName());
                        yield args[0];
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );

        RecoveryPlanChangeRepository changeRepo = repo(RecoveryPlanChangeRepository.class, changeStore, RecoveryPlanChange::getId);
        EmployeeRepository empRepo = repo(EmployeeRepository.class, empStore, Employee::getId);
        RecoveryService readOnlyService = new RecoveryService(
                null, null, null, empRepo, null, null, null, changeRepo,
                trackingConsentRepo, null, null, null, null, null, new ObjectMapper(), FIXED_CLOCK, true
        );

        List<RecoveryDtos.ConsentRequestSummary> roResult = readOnlyService.listMyConsents(empId);
        assertThat(roResult).hasSize(1);
        assertThat(roResult.get(0).status()).isEqualTo(ConsentStatus.PENDING);
        assertThat(overdue.getStatus()).isEqualTo(ConsentStatus.PENDING);
        assertThat(saveCalls).isEmpty();

        RecoveryService normalService = new RecoveryService(
                null, null, null, empRepo, null, null, null, changeRepo,
                trackingConsentRepo, null, null, null, null, null, new ObjectMapper(), FIXED_CLOCK, false
        );
        List<RecoveryDtos.ConsentRequestSummary> normalResult = normalService.listMyConsents(empId);
        assertThat(normalResult).hasSize(1);
        assertThat(normalResult.get(0).status()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(overdue.getStatus()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(saveCalls).containsExactly("saveAllAndFlush");
    }

    private Absence reportAbsence(UUID shiftId, UUID empId) {
        Shift s = shiftStore.get(shiftId);
        s.markDisrupted(FIXED_NOW);
        dutyStore.values().stream().filter(d -> d.getShiftId().equals(shiftId)).forEach(ShiftResponsibility::markUncovered);
        Absence abs = new Absence(UUID.randomUUID(), shiftId, empId, "Unexpected illness", AbsenceStatus.OPEN, managerUserId, FIXED_NOW);
        absenceStore.put(abs.getId(), abs);
        return abs;
    }

    @SuppressWarnings("unchecked")
    private static <R, E, ID> R repo(Class<R> type, Map<ID, E> store, Function<E, ID> idFn) {
        return (R) Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[]{type},
                (proxy, method, args) -> switch (method.getName()) {
                    case "existsById" -> store.containsKey(args[0]);
                    case "findById", "findByIdForUpdate" -> Optional.ofNullable(store.get(args[0]));
                    case "findSingletonForUpdate" -> Optional.ofNullable(store.get(RestaurantSettings.SINGLETON_ID));
                    case "findAll" -> new ArrayList<>(store.values());
                    case "findAllByOrderByEmployeeCodeAsc" -> store.values().stream()
                            .sorted(Comparator.comparing(e -> ((Employee) e).getEmployeeCode())).toList();
                    case "findAllById" -> {
                        Collection<ID> ids = (Collection<ID>) args[0];
                        yield ids.stream().map(store::get).filter(x -> x != null).toList();
                    }
                    case "save", "saveAndFlush" -> {
                        E entity = (E) args[0];
                        store.put(idFn.apply(entity), entity);
                        yield entity;
                    }
                    case "saveAll", "saveAllAndFlush" -> {
                        List<E> saved = new ArrayList<>();
                        for (E e : (Iterable<E>) args[0]) {
                            store.put(idFn.apply(e), e);
                            saved.add(e);
                        }
                        yield saved;
                    }
                    case "findByEmailIgnoreCase" -> store.values().stream()
                            .filter(e -> e instanceof User u && u.getEmail().equalsIgnoreCase((String) args[0]))
                            .findFirst();
                    case "findByIdEmployeeIdIn" -> {
                        Collection<UUID> ids = (Collection<UUID>) args[0];
                        yield store.values().stream()
                                .filter(e -> ids.contains(((EmployeeSkill) e).getEmployeeId())).toList();
                    }
                    case "findByEmployeeIdIn" -> {
                        Collection<UUID> ids = (Collection<UUID>) args[0];
                        yield store.values().stream()
                                .filter(e -> ids.contains(((EmployeeAvailability) e).getEmployeeId())).toList();
                    }
                    case "findActiveInDateWindow" -> {
                        LocalDate from = (LocalDate) args[0];
                        LocalDate to = (LocalDate) args[1];
                        yield store.values().stream()
                                .map(Shift.class::cast)
                                .filter(s -> s.getStatus() != ShiftStatus.CANCELLED
                                        && !s.getShiftDate().isBefore(from) && !s.getShiftDate().isAfter(to))
                                .sorted(Comparator.comparing(Shift::getId))
                                .toList();
                    }
                    case "findByIdInOrderByIdAscForUpdate" -> {
                        Collection<UUID> ids = (Collection<UUID>) args[0];
                        yield ids.stream().sorted().map(store::get).filter(x -> x != null).toList();
                    }
                    case "findByShiftIdIn" -> {
                        Collection<UUID> ids = (Collection<UUID>) args[0];
                        yield store.values().stream()
                                .filter(e -> ids.contains(((ShiftResponsibility) e).getShiftId())).toList();
                    }
                    case "findByEventDateBetween" -> {
                        LocalDate from = (LocalDate) args[0];
                        LocalDate to = (LocalDate) args[1];
                        yield store.values().stream()
                                .map(WorkloadLedger.class::cast)
                                .filter(l -> !l.getEventDate().isBefore(from) && !l.getEventDate().isAfter(to))
                                .toList();
                    }
                    case "findByRecoveryRunIdOrderByRankOrderAsc" -> store.values().stream()
                            .map(RecoveryPlan.class::cast)
                            .filter(p -> p.getRecoveryRunId().equals(args[0]))
                            .sorted(Comparator.comparingInt(RecoveryPlan::getRankOrder)).toList();
                    case "findByRecoveryRunIdIn" -> {
                        Collection<UUID> ids = (Collection<UUID>) args[0];
                        yield store.values().stream()
                                .map(RecoveryPlan.class::cast)
                                .filter(p -> ids.contains(p.getRecoveryRunId())).toList();
                    }
                    case "findByAbsenceIdOrderByCreatedAtDesc" -> store.values().stream()
                            .map(RecoveryRun.class::cast)
                            .filter(r -> r.getAbsenceId().equals(args[0]))
                            .sorted(Comparator.comparing(RecoveryRun::getCreatedAt).reversed()).toList();
                    case "findByPlanIdOrderByStepOrderAsc" -> store.values().stream()
                            .map(RecoveryPlanChange.class::cast)
                            .filter(c -> c.getPlanId().equals(args[0]))
                            .sorted(Comparator.comparingInt(RecoveryPlanChange::getStepOrder)).toList();
                    case "findByPlanIdInOrderByPlanIdAscStepOrderAsc" -> {
                        Collection<UUID> ids = (Collection<UUID>) args[0];
                        yield store.values().stream()
                                .map(RecoveryPlanChange.class::cast)
                                .filter(c -> ids.contains(c.getPlanId()))
                                .sorted(Comparator.comparing(RecoveryPlanChange::getPlanId)
                                        .thenComparingInt(RecoveryPlanChange::getStepOrder)).toList();
                    }
                    case "findByPlanIdOrderByRequestedAtAscEmployeeIdAsc" -> store.values().stream()
                            .map(ConsentRequest.class::cast)
                            .filter(c -> c.getPlanId().equals(args[0]))
                            .sorted(Comparator.comparing(ConsentRequest::getRequestedAt)
                                    .thenComparing(ConsentRequest::getEmployeeId)).toList();
                    default -> throw new UnsupportedOperationException("Unexpected repo call: " + method.getName());
                }
        );
    }
}
