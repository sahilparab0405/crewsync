package com.crewsync.engine;

import com.crewsync.engine.api.CandidatePlan;
import com.crewsync.engine.api.PlanType;
import com.crewsync.engine.api.RecoveryResult;
import com.crewsync.engine.api.RunStatus;
import com.crewsync.engine.constraint.ViolationCode;
import com.crewsync.engine.model.AvailabilityType;
import com.crewsync.engine.model.AvailabilityWindow;
import com.crewsync.engine.model.Criticality;
import com.crewsync.engine.model.Department;
import com.crewsync.engine.model.EmployeeState;
import com.crewsync.engine.model.PlanningSnapshot;
import com.crewsync.engine.model.PolicyConfig;
import com.crewsync.engine.model.ShiftDutyState;
import com.crewsync.engine.model.ShiftState;
import com.crewsync.engine.model.SkillGrant;
import com.crewsync.engine.planner.BoundedChainRepairPlanner;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BoundedChainRepairPlannerTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate FRI = LocalDate.of(2026, 12, 25);
    private static final UUID SKILL_GRILL = UUID.randomUUID();
    private static final UUID SKILL_BAR = UUID.randomUUID();
    private static final UUID SKILL_BAR_CERT = UUID.randomUUID();

    private final BoundedChainRepairPlanner planner = new BoundedChainRepairPlanner();
    private final NaiveConstraintVerifier verifier = new NaiveConstraintVerifier();

    private Instant ist(LocalDate date, int hour, int min) {
        return date.atTime(hour, min).atZone(IST).toInstant();
    }

    private List<AvailabilityWindow> fullDayOptIn(DayOfWeek dow) {
        return List.of(new AvailabilityWindow(AvailabilityType.RECURRING_AVAILABLE, dow, null, LocalTime.of(0, 0), LocalTime.MAX));
    }

    @Test
    void workedExample1TwoStepCascadeBeatsDirectOvertimeAndStaysUnder48hCap() {
        PolicyConfig policy = PolicyConfig.demoDefaults(); // 9h/540m, 48h/2880m hard cap, 10h/600m rest, 40h/2400m OT

        EmployeeState vikram = new EmployeeState(UUID.randomUUID(), "Vikram", Department.KITCHEN, true, 2400, null,
                Map.of(SKILL_GRILL, new SkillGrant(3, false, null)), fullDayOptIn(DayOfWeek.FRIDAY), 0);
        // Maya: 38h (2280m) + 8h (480m) recent extra -> Fri 6h pushes to 44h (<= 48h hard cap, +240m OT!)
        EmployeeState maya = new EmployeeState(UUID.randomUUID(), "Maya", Department.KITCHEN, true, 2400, null,
                Map.of(SKILL_GRILL, new SkillGrant(2, false, null)), fullDayOptIn(DayOfWeek.FRIDAY), 480);
        // Rohan: on Bar Support [STANDARD] Fri 17-23 (30h), cross-trained GRILL L2
        EmployeeState rohan = new EmployeeState(UUID.randomUUID(), "Rohan", Department.BAR, true, 2400, null,
                Map.of(SKILL_GRILL, new SkillGrant(2, false, null), SKILL_BAR, new SkillGrant(1, false, null)),
                fullDayOptIn(DayOfWeek.FRIDAY), 0);
        // Neha: off Friday, BARTENDER L2, 20h/30h target
        EmployeeState neha = new EmployeeState(UUID.randomUUID(), "Neha", Department.BAR, true, 1800, null,
                Map.of(SKILL_BAR, new SkillGrant(2, false, null)), fullDayOptIn(DayOfWeek.FRIDAY), 0);

        ShiftDutyState grillLead = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Grill Station Lead",
                Criticality.CRITICAL, SKILL_GRILL, 2, false, false, vikram.id());
        ShiftDutyState barSupport = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Bar Support",
                Criticality.STANDARD, SKILL_BAR, 1, false, false, rohan.id());

        ShiftState s1 = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), true, vikram.id(), List.of(grillLead));
        ShiftState s2 = new ShiftState(UUID.randomUUID(), Department.BAR, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), true, rohan.id(), List.of(barSupport));

        // Maya already scheduled 38h (Mon-Thu 4x8h + Tue? Use 4x8h=32h + Wed? Keep <= 9h/day!)
        List<ShiftState> shifts = List.of(
                s1, s2,
                new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.minusDays(4), ist(FRI.minusDays(4), 9, 0), ist(FRI.minusDays(4), 18, 0), false, maya.id(), List.of()), // 9h
                new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.minusDays(3), ist(FRI.minusDays(3), 9, 0), ist(FRI.minusDays(3), 18, 0), false, maya.id(), List.of()), // 9h
                new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.minusDays(2), ist(FRI.minusDays(2), 9, 0), ist(FRI.minusDays(2), 18, 0), false, maya.id(), List.of()), // 9h
                new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.minusDays(1), ist(FRI.minusDays(1), 9, 0), ist(FRI.minusDays(1), 18, 0), false, maya.id(), List.of()), // 9h
                new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.plusDays(1), ist(FRI.plusDays(1), 12, 0), ist(FRI.plusDays(1), 14, 0), false, maya.id(), List.of()), // 2h -> 38h total!
                new ShiftState(UUID.randomUUID(), Department.BAR, FRI.minusDays(4), ist(FRI.minusDays(4), 10, 0), ist(FRI.minusDays(4), 18, 0), false, rohan.id(), List.of()),
                new ShiftState(UUID.randomUUID(), Department.BAR, FRI.minusDays(3), ist(FRI.minusDays(3), 10, 0), ist(FRI.minusDays(3), 18, 0), false, rohan.id(), List.of()),
                new ShiftState(UUID.randomUUID(), Department.BAR, FRI.minusDays(2), ist(FRI.minusDays(2), 10, 0), ist(FRI.minusDays(2), 18, 0), false, rohan.id(), List.of()),
                new ShiftState(UUID.randomUUID(), Department.BAR, FRI.minusDays(4), ist(FRI.minusDays(4), 10, 0), ist(FRI.minusDays(4), 15, 0), false, neha.id(), List.of()),
                new ShiftState(UUID.randomUUID(), Department.BAR, FRI.minusDays(3), ist(FRI.minusDays(3), 10, 0), ist(FRI.minusDays(3), 15, 0), false, neha.id(), List.of()),
                new ShiftState(UUID.randomUUID(), Department.BAR, FRI.minusDays(2), ist(FRI.minusDays(2), 10, 0), ist(FRI.minusDays(2), 15, 0), false, neha.id(), List.of()),
                new ShiftState(UUID.randomUUID(), Department.BAR, FRI.minusDays(1), ist(FRI.minusDays(1), 10, 0), ist(FRI.minusDays(1), 15, 0), false, neha.id(), List.of())
        );

        PlanningSnapshot snapshot = new PlanningSnapshot(policy, s1.id(), vikram.id(), List.of(vikram, maya, rohan, neha), shifts);
        RecoveryResult result = planner.plan(snapshot);

        assertThat(result.status()).isEqualTo(RunStatus.FEASIBLE_PLANS_FOUND);
        assertThat(result.plans()).hasSize(2);
        assertThat(result.plans().get(0).planType()).isEqualTo(PlanType.TWO_STEP_CASCADE);
        assertThat(result.plans().get(0).overtimeMinutesAdded()).isZero();
        assertThat(result.plans().get(1).planType()).isEqualTo(PlanType.DIRECT_REPLACEMENT);
        assertThat(result.plans().get(1).overtimeMinutesAdded()).isEqualTo(240); // 44h vs 40h OT threshold (<= 48h cap!)
        assertThat(result.plans().get(0).totalPenalty()).isLessThan(result.plans().get(1).totalPenalty());

        for (CandidatePlan plan : result.plans()) {
            assertThat(verifier.verifyPlan(snapshot, plan)).isEmpty();
        }
    }

    @Test
    void workedExample2ReportsPureInfeasibleWithExactRejectionCounts() {
        PolicyConfig policy = PolicyConfig.demoDefaults();
        EmployeeState arjun = new EmployeeState(UUID.randomUUID(), "Arjun", Department.BAR, true, 2400, null,
                Map.of(SKILL_BAR_CERT, new SkillGrant(3, true, FRI.plusMonths(6))), fullDayOptIn(DayOfWeek.FRIDAY), 0);
        EmployeeState noCert = new EmployeeState(UUID.randomUUID(), "NoCert", Department.FOH, true, 2400, null,
                Map.of(), fullDayOptIn(DayOfWeek.FRIDAY), 0);
        EmployeeState expired = new EmployeeState(UUID.randomUUID(), "Expired", Department.BAR, true, 2400, null,
                Map.of(SKILL_BAR_CERT, new SkillGrant(2, true, FRI.minusDays(1))), fullDayOptIn(DayOfWeek.FRIDAY), 0);
        EmployeeState unavail = new EmployeeState(UUID.randomUUID(), "NoOptIn", Department.BAR, true, 2400, null,
                Map.of(SKILL_BAR_CERT, new SkillGrant(2, true, FRI.plusMonths(3))), List.of(), 0);

        ShiftDutyState barLead = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Bar Lead",
                Criticality.CRITICAL, SKILL_BAR_CERT, 1, true, false, arjun.id());
        ShiftState shift = new ShiftState(UUID.randomUUID(), Department.BAR, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), true, arjun.id(), List.of(barLead));

        PlanningSnapshot snapshot = new PlanningSnapshot(policy, shift.id(), arjun.id(), List.of(arjun, noCert, expired, unavail), List.of(shift));
        RecoveryResult result = planner.plan(snapshot);

        assertThat(result.status()).isEqualTo(RunStatus.INFEASIBLE);
        assertThat(result.isProvenInfeasible()).isTrue();
        assertThat(result.plans()).isEmpty();
        assertThat(result.diagnostics().gaps()).hasSize(1);
        Map<ViolationCode, Integer> counts = result.diagnostics().gaps().get(0).rejectionCounts();
        assertThat(counts.values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(4);
        assertThat(counts.get(ViolationCode.EMPLOYEE_ABSENT)).isEqualTo(1);
        assertThat(counts.get(ViolationCode.SKILL_MISSING)).isEqualTo(1);
        assertThat(counts.get(ViolationCode.CERT_EXPIRED)).isEqualTo(1);
        assertThat(counts.get(ViolationCode.EMPLOYEE_UNAVAILABLE)).isEqualTo(1);
    }

    @Test
    void resultsAreDeterministicAndSafetyGuardsTruncateCleanly() {
        PlanningSnapshot snapshot = buildRandomSnapshot(new Random(42), 12);
        RecoveryResult baseline = planner.plan(snapshot);
        for (int i = 0; i < 20; i++) {
            RecoveryResult repeat = planner.plan(snapshot);
            assertThat(repeat.status()).isEqualTo(baseline.status());
            assertThat(repeat.plans()).isEqualTo(baseline.plans());
        }

        PolicyConfig tight = new PolicyConfig(IST, 600, 540, 2880, 2400, 14, 2, 1000L, 2, 8, 3);
        PlanningSnapshot tightSnap = new PlanningSnapshot(tight, snapshot.absentShiftId(), snapshot.absentEmployeeId(), snapshot.employees(), snapshot.shifts());
        RecoveryResult truncated = planner.plan(tightSnap);
        assertThat(truncated.truncatedBySafetyGuard()).isTrue();
    }

    @Test
    void truncatedSearchWithZeroPlansDoesNotClaimProvenInfeasibility() {
        // Ensure employee #1 (lowest UUID) is absent and employee #2 (higher UUID) IS eligible
        UUID lowId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID highId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        EmployeeState absent = new EmployeeState(lowId, "Absent", Department.KITCHEN, true, 2400, null, Map.of(), fullDayOptIn(DayOfWeek.FRIDAY), 0);
        EmployeeState eligible = new EmployeeState(highId, "Eligible", Department.KITCHEN, true, 2400, null, Map.of(), fullDayOptIn(DayOfWeek.FRIDAY), 0);
        ShiftState shift = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), true, absent.id(), List.of());

        // maxNodes = 1 stops after inspecting ONLY the absent employee — never reaches eligible!
        PolicyConfig oneNode = new PolicyConfig(IST, 600, 540, 2880, 2400, 14, 2, 1000L, 1, 8, 3);
        PlanningSnapshot snap = new PlanningSnapshot(oneNode, shift.id(), absent.id(), List.of(absent, eligible), List.of(shift));
        RecoveryResult res = planner.plan(snap);

        assertThat(res.truncatedBySafetyGuard()).isTrue();
        assertThat(res.isProvenInfeasible()).isFalse();
        assertThat(res.diagnostics().gaps()).hasSize(1);
        assertThat(res.diagnostics().gaps().get(0).suggestedActions())
                .anyMatch(s -> s.contains("NOT proven"))
                .noneMatch(s -> s.contains("No eligible employee satisfies"));
    }

    @Test
    void independentNaiveVerifierPassesAcross200SeededRandomSnapshots() {
        Random random = new Random(20261222L);
        int feasibleCount = 0;
        for (int seed = 0; seed < 200; seed++) {
            int empCount = 12 + random.nextInt(4); // 12–15 employees
            PlanningSnapshot snapshot = buildRandomSnapshot(new Random(seed * 997L + random.nextInt(100)), empCount);
            RecoveryResult result = planner.plan(snapshot);

            if (result.status() == RunStatus.FEASIBLE_PLANS_FOUND) {
                feasibleCount++;
                assertThat(result.plans()).isNotEmpty().hasSizeLessThanOrEqualTo(3);
                for (CandidatePlan plan : result.plans()) {
                    List<String> violations = verifier.verifyPlan(snapshot, plan);
                    assertThat(violations)
                            .as("Seed %d plan %s violated hard constraints: %s", seed, plan.planType(), violations)
                            .isEmpty();
                }
            } else {
                assertThat(result.plans()).isEmpty();
                assertThat(result.diagnostics().gaps()).isNotEmpty();
            }
        }
        assertThat(feasibleCount).as("Randomized suite should exercise feasible plans broadly").isGreaterThan(50);
    }

    @Test
    void optionalObservationalBenchmarkLogsMedianLatency() {
        PlanningSnapshot snapshot = buildRandomSnapshot(new Random(777L), 12);
        // Warm-up
        for (int i = 0; i < 10; i++) {
            planner.plan(snapshot);
        }
        long[] samplesMs = new long[20];
        for (int i = 0; i < samplesMs.length; i++) {
            long start = System.nanoTime();
            planner.plan(snapshot);
            samplesMs[i] = (System.nanoTime() - start) / 1_000_000L;
        }
        Arrays.sort(samplesMs);
        long medianMs = samplesMs[samplesMs.length / 2];
        // Observational only — NOT a mandatory pass/fail latency gate per FINAL_DECISIONS.md!
        System.out.println("[OBSERVATIONAL BENCHMARK] 12-staff median recovery time: " + medianMs + " ms (safety budget: 1000 ms)");
        assertThat(medianMs).isGreaterThanOrEqualTo(0);
    }

    private PlanningSnapshot buildRandomSnapshot(Random rnd, int empCount) {
        PolicyConfig policy = PolicyConfig.demoDefaults();
        List<EmployeeState> employees = new ArrayList<>();
        Department[] depts = Department.values();
        UUID[] skillPool = {SKILL_GRILL, SKILL_BAR, SKILL_BAR_CERT};

        for (int i = 0; i < empCount; i++) {
            Map<UUID, SkillGrant> skills = new HashMap<>();
            for (UUID sk : skillPool) {
                if (rnd.nextDouble() < 0.55) {
                    int prof = 1 + rnd.nextInt(3);
                    boolean cert = sk.equals(SKILL_BAR_CERT) && rnd.nextDouble() < 0.65;
                    LocalDate expiry = cert ? (rnd.nextDouble() < 0.8 ? FRI.plusDays(30) : FRI.minusDays(5)) : null;
                    skills.put(sk, new SkillGrant(prof, cert, expiry));
                }
            }
            List<AvailabilityWindow> avail = rnd.nextDouble() < 0.78 ? fullDayOptIn(DayOfWeek.FRIDAY) : List.of();
            employees.add(new EmployeeState(
                    UUID.randomUUID(), "Emp-" + i, depts[rnd.nextInt(depts.length)],
                    rnd.nextDouble() < 0.92,
                    1800 + rnd.nextInt(3) * 300,
                    null, skills, avail, rnd.nextInt(4) * 120
            ));
        }

        EmployeeState absentEmp = employees.get(0);
        UUID reqSkill = skillPool[rnd.nextInt(skillPool.length)];
        boolean reqCert = reqSkill.equals(SKILL_BAR_CERT);
        ShiftDutyState mainDuty = new ShiftDutyState(
                UUID.randomUUID(), UUID.randomUUID(), "Main Duty",
                rnd.nextBoolean() ? Criticality.CRITICAL : Criticality.HIGH,
                reqSkill, 1 + rnd.nextInt(2), reqCert, rnd.nextBoolean(), absentEmp.id()
        );
        ShiftState absentShift = new ShiftState(
                UUID.randomUUID(), depts[rnd.nextInt(depts.length)], FRI,
                ist(FRI, 17, 0), ist(FRI, 23, 0), true, absentEmp.id(), List.of(mainDuty)
        );

        List<ShiftState> shifts = new ArrayList<>();
        shifts.add(absentShift);

        for (int i = 1; i < empCount; i++) {
            EmployeeState e = employees.get(i);
            // Some overlapping Fri shifts (potential 2-step cascade sources or conflicts!)
            if (rnd.nextDouble() < 0.35) {
                ShiftDutyState d = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Support",
                        Criticality.STANDARD, SKILL_BAR, 1, false, true, e.id());
                shifts.add(new ShiftState(UUID.randomUUID(), Department.BAR, FRI,
                        ist(FRI, 17, 0), ist(FRI, 23, 0), rnd.nextBoolean(), e.id(), List.of(d)));
            }
            // Some Sat morning shifts (potential H5 rest violations!)
            if (rnd.nextDouble() < 0.30) {
                shifts.add(new ShiftState(UUID.randomUUID(), e.department(), FRI.plusDays(1),
                        ist(FRI.plusDays(1), 7 + rnd.nextInt(4), 0), ist(FRI.plusDays(1), 15, 0), false, e.id(), List.of()));
            }
            // Some prior-week-day shifts (varied weekly hours toward 48h cap!)
            int days = rnd.nextInt(5);
            for (int d = 1; d <= days; d++) {
                shifts.add(new ShiftState(UUID.randomUUID(), e.department(), FRI.minusDays(d),
                        ist(FRI.minusDays(d), 10, 0), ist(FRI.minusDays(d), 18, 0), false, e.id(), List.of()));
            }
        }
        return new PlanningSnapshot(policy, absentShift.id(), absentEmp.id(), employees, shifts);
    }
}
