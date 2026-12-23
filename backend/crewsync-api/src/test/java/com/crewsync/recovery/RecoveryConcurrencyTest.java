package com.crewsync.recovery;

import com.crewsync.absence.Absence;
import com.crewsync.absence.AbsenceRepository;
import com.crewsync.absence.AbsenceStatus;
import com.crewsync.engine.api.ChangeType;
import com.crewsync.engine.api.PlanType;
import com.crewsync.engine.constraint.HardConstraintChecker;
import com.crewsync.engine.explain.ExplanationBuilder;
import com.crewsync.engine.fairness.FairnessCalculator;
import com.crewsync.engine.fairness.FairnessConfig;
import com.crewsync.engine.model.PolicyConfig;
import com.crewsync.engine.planner.BoundedChainRepairPlanner;
import com.crewsync.engine.scoring.ScoreBreakdown;
import com.crewsync.engine.scoring.SoftScorer;
import com.crewsync.engine.scoring.SoftWeights;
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
import com.crewsync.shared.AuditLog;
import com.crewsync.shared.AuditLogRepository;
import com.crewsync.shared.AuditService;
import com.crewsync.workforce.AvailabilityType;
import com.crewsync.workforce.Department;
import com.crewsync.workforce.Employee;
import com.crewsync.workforce.EmployeeAvailability;
import com.crewsync.workforce.EmployeeAvailabilityRepository;
import com.crewsync.workforce.EmployeeRepository;
import com.crewsync.workforce.EmployeeSkillRepository;
import com.crewsync.workforce.ResponsibilityRepository;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Service-level concurrent double-commit verification simulating PostgreSQL
 * PESSIMISTIC_WRITE serialization on RecoveryPlanRepository.findByIdForUpdate.
 * Note: Does NOT replace live PostgreSQL FOR UPDATE verification (pending Neon credentials).
 */
class RecoveryConcurrencyTest {

    @Test
    void twoConcurrentCommitsYieldExactlyOneSuccessOne409AndOneLedgerEntry() throws Exception {
        Instant now = Instant.parse("2026-12-21T08:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        LocalDate fri = LocalDate.of(2026, 12, 25);
        Instant start = Instant.parse("2026-12-25T11:30:00Z");
        Instant end = Instant.parse("2026-12-25T17:30:00Z");

        UUID mgrId = UUID.randomUUID();
        UUID absEmpId = UUID.randomUUID();
        UUID subEmpId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        UUID absId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();

        Employee absentEmp = new Employee(absEmpId, "EMP-1", "Absent", Department.KITCHEN, 2400, null, true, now);
        Employee subEmp = new Employee(subEmpId, "EMP-2", "Sub", Department.KITCHEN, 2400, null, true, now);
        Shift shift = new Shift(shiftId, Department.KITCHEN, fri, start, end, absEmpId, ShiftStatus.DISRUPTED, true, now);
        EmployeeAvailability avail = new EmployeeAvailability(UUID.randomUUID(), subEmpId,
                AvailabilityType.RECURRING_AVAILABLE, (short) 5, null, LocalTime.of(0, 0), LocalTime.MAX, null);
        Absence absence = new Absence(absId, shiftId, absEmpId, "Sick", AbsenceStatus.READY_FOR_APPROVAL, mgrId, now);

        RestaurantSettings settings = new RestaurantSettings(RestaurantSettings.SINGLETON_ID, "Harbour Hearth Bistro",
                "Asia/Kolkata", 600, 540, 2880, 2400, 14, (short) 2, 120, now);

        // Compute true hash matching current state
        var snapPolicy = PolicyConfig.demoDefaults();
        var snap = new com.crewsync.engine.model.PlanningSnapshot(
                snapPolicy, shiftId, absEmpId,
                List.of(
                        new com.crewsync.engine.model.EmployeeState(absEmpId, "Absent", com.crewsync.engine.model.Department.KITCHEN, true, 2400, null, Map.of(), List.of(), 0),
                        new com.crewsync.engine.model.EmployeeState(subEmpId, "Sub", com.crewsync.engine.model.Department.KITCHEN, true, 2400, null, Map.of(), List.of(
                                new com.crewsync.engine.model.AvailabilityWindow(com.crewsync.engine.model.AvailabilityType.RECURRING_AVAILABLE, java.time.DayOfWeek.FRIDAY, null, LocalTime.of(0, 0), LocalTime.MAX)
                        ), 0)
                ),
                List.of(new com.crewsync.engine.model.ShiftState(shiftId, com.crewsync.engine.model.Department.KITCHEN, fri, start, end, true, absEmpId, List.of()))
        );
        String validHash = SnapshotHasher.sha256(snap, Map.of(absEmpId, 0, subEmpId, 0), Map.of(shiftId, 0), List.of(avail), List.of(shift), List.of(), List.of());

        RecoveryRun run = new RecoveryRun(runId, absId, mgrId, com.crewsync.engine.api.RunStatus.FEASIBLE_PLANS_FOUND,
                "1.0.0", (short) 2, 2, 1, validHash, "{\"gaps\":[]}", now);
        ObjectMapper om = new ObjectMapper();
        RecoveryPlan plan = new RecoveryPlan(planId, runId, (short) 1, PlanType.DIRECT_REPLACEMENT,
                BigDecimal.valueOf(10.0), 0, (short) 1, (short) 1, (short) 0,
                PlanApprovalStatus.READY_FOR_APPROVAL, "Best", "Assign Sub",
                om.writeValueAsString(new ScoreBreakdown(0, 0, 10)), validHash, now);
        RecoveryPlanChange change = new RecoveryPlanChange(UUID.randomUUID(), planId, (short) 1,
                ChangeType.ASSIGN_SHIFT, shiftId, null, absEmpId, subEmpId, 360, "Cover shift");
        ConsentRequest consent = new ConsentRequest(UUID.randomUUID(), planId, subEmpId,
                ConsentStatus.ACCEPTED, "Cover?", now, now.plusSeconds(3600));

        Map<UUID, WorkloadLedger> ledgerStore = new ConcurrentHashMap<>();
        Map<UUID, AuditLog> auditStore = new ConcurrentHashMap<>();
        List<String> lockOrder = java.util.Collections.synchronizedList(new ArrayList<>());
        ReentrantLock settingsFence = new ReentrantLock(true);
        ReentrantLock planRowLock = new ReentrantLock(true);

        RestaurantSettingsRepository fenceRepo = proxy(RestaurantSettingsRepository.class, (m, a) -> switch (m.getName()) {
            case "findSingletonForUpdate" -> {
                settingsFence.lock();
                lockOrder.add("SETTINGS_LOCK");
                yield Optional.of(settings);
            }
            case "findById" -> Optional.of(settings);
            default -> Optional.empty();
        });

        RecoveryPlanRepository planRepo = proxy(RecoveryPlanRepository.class, (m, a) -> switch (m.getName()) {
            case "findByIdForUpdate" -> {
                planRowLock.lock();
                lockOrder.add("PLAN_LOCK");
                yield Optional.of(plan);
            }
            case "findByRecoveryRunIdIn" -> List.of(plan);
            case "saveAndFlush" -> plan;
            default -> List.of();
        });

        RecoveryService service = new RecoveryService(
                proxy(AbsenceRepository.class, (m, a) -> "findById".equals(m.getName()) ? Optional.of(absence) : absence),
                proxy(ShiftRepository.class, (m, a) -> switch (m.getName()) {
                    case "findById" -> Optional.of(shift);
                    case "findByIdInOrderByIdAscForUpdate" -> {
                        lockOrder.add("SHIFTS_LOCK");
                        yield List.of(shift);
                    }
                    case "findActiveInDateWindow" -> List.of(shift);
                    case "saveAllAndFlush" -> a[0];
                    default -> List.of();
                }),
                proxy(ShiftResponsibilityRepository.class, (m, a) -> List.of()),
                proxy(EmployeeRepository.class, (m, a) -> List.of(absentEmp, subEmp)),
                fenceRepo,
                proxy(RecoveryRunRepository.class, (m, a) -> switch (m.getName()) {
                    case "findById" -> Optional.of(run);
                    case "findByAbsenceIdOrderByCreatedAtDesc" -> List.of(run);
                    default -> List.of();
                }),
                planRepo,
                proxy(RecoveryPlanChangeRepository.class, (m, a) -> List.of(change)),
                proxy(ConsentRequestRepository.class, (m, a) -> List.of(consent)),
                proxy(WorkloadLedgerRepository.class, (m, a) -> switch (m.getName()) {
                    case "saveAllAndFlush" -> {
                        for (WorkloadLedger w : (Iterable<WorkloadLedger>) a[0]) {
                            ledgerStore.put(w.getId(), w);
                        }
                        yield a[0];
                    }
                    default -> List.of();
                }),
                new SnapshotMapper(
                        proxy(RestaurantSettingsRepository.class, (m, a) -> Optional.of(settings)),
                        proxy(EmployeeRepository.class, (m, a) -> List.of(absentEmp, subEmp)),
                        proxy(EmployeeSkillRepository.class, (m, a) -> List.of()),
                        proxy(EmployeeAvailabilityRepository.class, (m, a) -> List.of(avail)),
                        proxy(ShiftRepository.class, (m, a) -> switch (m.getName()) {
                            case "findById" -> Optional.of(shift);
                            case "findActiveInDateWindow" -> List.of(shift);
                            default -> List.of();
                        }),
                        proxy(ShiftResponsibilityRepository.class, (m, a) -> List.of()),
                        proxy(ResponsibilityRepository.class, (m, a) -> List.of()),
                        proxy(WorkloadLedgerRepository.class, (m, a) -> List.of())
                ),
                new BoundedChainRepairPlanner(new HardConstraintChecker(), new SoftScorer(SoftWeights.defaults(), new FairnessCalculator(FairnessConfig.defaults())), new ExplanationBuilder()),
                new HardConstraintChecker(),
                new AuditService(proxy(AuditLogRepository.class, (m, a) -> {
                    AuditLog log = (AuditLog) a[0];
                    auditStore.put(log.getId(), log);
                    return log;
                }), om),
                om,
                clock
        );

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Runnable task = () -> {
                ready.countDown();
                try {
                    go.await();
                    service.commitPlan(planId, 0, mgrId);
                    successes.incrementAndGet();
                } catch (ApiException ex) {
                    if (ex.getStatus().value() == 409 && "PLAN_ALREADY_COMMITTED".equals(ex.getCode())) {
                        conflicts.incrementAndGet();
                    } else {
                        throw ex;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    if (planRowLock.isHeldByCurrentThread()) {
                        planRowLock.unlock();
                    }
                    if (settingsFence.isHeldByCurrentThread()) {
                        settingsFence.unlock();
                    }
                }
            };
            Future<?> f1 = pool.submit(task);
            Future<?> f2 = pool.submit(task);
            ready.await();
            go.countDown();
            f1.get();
            f2.get();
        }

        assertThat(successes.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);
        // Verify exact lock acquisition hierarchy on the winning commit: settings(1) -> plan -> shifts
        assertThat(lockOrder.subList(0, 3)).containsExactly("SETTINGS_LOCK", "PLAN_LOCK", "SHIFTS_LOCK");
        assertThat(ledgerStore).hasSize(1);
        assertThat(shift.getAssignedEmployeeId()).isEqualTo(subEmpId);
        assertThat(shift.getStatus()).isEqualTo(ShiftStatus.RECOVERED);
        assertThat(auditStore).hasSize(1);
    }

    @Test
    void competingScheduleMutationWaitsUntilCommitReleasesSettingsFence() throws Exception {
        Instant now = Instant.parse("2026-12-21T08:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        LocalDate fri = LocalDate.of(2026, 12, 25);
        Instant start = Instant.parse("2026-12-25T11:30:00Z");
        Instant end = Instant.parse("2026-12-25T17:30:00Z");
        RestaurantSettings settings = new RestaurantSettings(RestaurantSettings.SINGLETON_ID, "Harbour Hearth Bistro",
                "Asia/Kolkata", 600, 540, 2880, 2400, 14, (short) 2, 120, now);

        ReentrantLock settingsFence = new ReentrantLock(true);
        List<String> events = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch fenceAcquired = new CountDownLatch(1);
        CountDownLatch releaseCommit = new CountDownLatch(1);

        RestaurantSettingsRepository fenceRepo = proxy(RestaurantSettingsRepository.class, (m, a) -> switch (m.getName()) {
            case "findSingletonForUpdate" -> {
                settingsFence.lock();
                yield Optional.of(settings);
            }
            case "findById" -> Optional.of(settings);
            default -> Optional.empty();
        });

        com.crewsync.scheduling.SchedulingService schedulingService = new com.crewsync.scheduling.SchedulingService(
                proxy(ShiftRepository.class, (m, a) -> switch (m.getName()) {
                    case "saveAndFlush" -> {
                        events.add("SCHEDULE_WRITE");
                        yield a[0];
                    }
                    default -> List.of();
                }),
                proxy(ShiftResponsibilityRepository.class, (m, a) -> List.of()),
                proxy(EmployeeRepository.class, (m, a) -> List.of()),
                proxy(ResponsibilityRepository.class, (m, a) -> List.of()),
                fenceRepo,
                new AuditService(proxy(AuditLogRepository.class, (m, a) -> a[0]), new ObjectMapper()),
                clock
        );

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<?> commitHolder = pool.submit(() -> {
                fenceRepo.findSingletonForUpdate();
                try {
                    events.add("COMMIT_ACQUIRED_FENCE");
                    fenceAcquired.countDown();
                    releaseCommit.await();
                    events.add("COMMIT_DONE");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    settingsFence.unlock();
                }
            });

            fenceAcquired.await();
            Future<?> writer = pool.submit(() -> {
                try {
                    schedulingService.create(new com.crewsync.scheduling.SchedulingDtos.CreateShiftRequest(
                            Department.BAR, start, end, null, false, List.of()), UUID.randomUUID());
                } finally {
                    if (settingsFence.isHeldByCurrentThread()) {
                        settingsFence.unlock();
                    }
                }
            });

            // Wait briefly and confirm the writer has NOT passed the fence while commit holds it
            Thread.sleep(100);
            assertThat(events).containsExactly("COMMIT_ACQUIRED_FENCE");

            releaseCommit.countDown();
            commitHolder.get();
            writer.get();
        }

        assertThat(events).containsExactly("COMMIT_ACQUIRED_FENCE", "COMMIT_DONE", "SCHEDULE_WRITE");
    }

    @FunctionalInterface
    interface RepoHandler {
        Object handle(java.lang.reflect.Method method, Object[] args);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> iface, RepoHandler handler) {
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, (p, m, a) -> handler.handle(m, a));
    }
}
