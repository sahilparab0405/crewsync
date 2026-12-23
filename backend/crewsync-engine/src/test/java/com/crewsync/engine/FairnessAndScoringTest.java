package com.crewsync.engine;

import com.crewsync.engine.api.ChangeType;
import com.crewsync.engine.api.PlanAction;
import com.crewsync.engine.fairness.FairnessCalculator;
import com.crewsync.engine.fairness.FairnessConfig;
import com.crewsync.engine.model.Criticality;
import com.crewsync.engine.model.Department;
import com.crewsync.engine.model.EmployeeState;
import com.crewsync.engine.model.PlanningSnapshot;
import com.crewsync.engine.model.PolicyConfig;
import com.crewsync.engine.model.ShiftDutyState;
import com.crewsync.engine.model.ShiftState;
import com.crewsync.engine.scoring.SoftScorer;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FairnessAndScoringTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate FRI = LocalDate.of(2026, 12, 25);

    private final PolicyConfig policy = PolicyConfig.demoDefaults();
    private final FairnessCalculator calculator = new FairnessCalculator(FairnessConfig.defaults());

    @Test
    void higherRecentExtraWorkloadStrictlyIncreasesBurdenAndPenalty() {
        EmployeeState rested = new EmployeeState(UUID.randomUUID(), "Rested", Department.KITCHEN, true, 2400, null, Map.of(), List.of(), 0);
        EmployeeState tired = new EmployeeState(UUID.randomUUID(), "Tired", Department.KITCHEN, true, 2400, null, Map.of(), List.of(), 480);

        double restedBurden = calculator.burdenIndex(rested, 2280, policy.fairnessLookbackDays());
        double tiredBurden = calculator.burdenIndex(tired, 2280, policy.fairnessLookbackDays());
        assertThat(tiredBurden).isGreaterThan(restedBurden);

        double penaltyAssignRested = calculator.calculatePenalty(
                List.of(rested, tired),
                Map.of(rested.id(), 2640, tired.id(), 2280),
                Map.of(rested.id(), 360),
                policy
        );
        double penaltyAssignTired = calculator.calculatePenalty(
                List.of(rested, tired),
                Map.of(rested.id(), 2280, tired.id(), 2640),
                Map.of(tired.id(), 360),
                policy
        );
        assertThat(penaltyAssignTired).isGreaterThan(penaltyAssignRested);
    }

    @Test
    void burdenIndexIsClampedAtConfiguredMaxRatio() {
        EmployeeState extreme = new EmployeeState(UUID.randomUUID(), "Extreme", Department.KITCHEN, true, 600, null, Map.of(), List.of(), 5000);
        assertThat(calculator.burdenIndex(extreme, 5000, 14)).isEqualTo(FairnessConfig.defaults().maxRatioClamp());
    }

    @Test
    void alreadyOverloadedEmployeeWithZeroAddedMinutesIncursNoOverloadTax() {
        EmployeeState overloaded = new EmployeeState(UUID.randomUUID(), "Over", Department.KITCHEN, true, 1200, null, Map.of(), List.of(), 600);
        double b = calculator.burdenIndex(overloaded, 1800, 14);
        assertThat(b).isGreaterThan(FairnessConfig.defaults().overloadThreshold());

        // Single employee -> stddev == 0, and added == 0 -> overload tax MUST be 0
        double penalty = calculator.calculatePenalty(List.of(overloaded), Map.of(overloaded.id(), 1800), Map.of(), policy);
        assertThat(penalty).isZero();
    }

    @Test
    void peakMoveIsCountedOnlyOnceWhenBothCascadeStepsReferenceSamePeakSourceShift() {
        Instant start = FRI.atTime(17, 0).atZone(IST).toInstant();
        Instant end = FRI.atTime(23, 0).atZone(IST).toInstant();

        EmployeeState absent = new EmployeeState(UUID.randomUUID(), "Absent", Department.KITCHEN, true, 2400, null, Map.of(), List.of(), 0);
        EmployeeState mover = new EmployeeState(UUID.randomUUID(), "Rohan", Department.BAR, true, 2400, null, Map.of(), List.of(), 0);
        EmployeeState backfill = new EmployeeState(UUID.randomUUID(), "Neha", Department.BAR, true, 1800, null, Map.of(), List.of(), 0);

        ShiftDutyState d1 = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Grill", Criticality.CRITICAL, null, 1, false, false, absent.id());
        ShiftDutyState d2 = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Bar", Criticality.STANDARD, null, 1, false, false, mover.id());
        ShiftState absentShift = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI, start, end, true, absent.id(), List.of(d1));
        ShiftState peakSource = new ShiftState(UUID.randomUUID(), Department.BAR, FRI, start, end, true, mover.id(), List.of(d2));

        PlanningSnapshot snap = new PlanningSnapshot(policy, absentShift.id(), absent.id(),
                List.of(absent, mover, backfill), List.of(absentShift, peakSource));

        // Intentionally use REASSIGN_SHIFT on BOTH absentShift and peakSource (the exact pattern that double-counted before!)
        PlanAction step1 = new PlanAction(1, ChangeType.REASSIGN_SHIFT, absentShift.id(), null, absent.id(), mover.id(), 0, "Move to absent shift");
        PlanAction step2 = new PlanAction(2, ChangeType.REASSIGN_SHIFT, peakSource.id(), null, mover.id(), backfill.id(), 360, "Backfill peak source");

        SoftScorer scorer = new SoftScorer();
        SoftScorer.ScoredMetrics metrics = scorer.score(snap, List.of(step1, step2));
        // 30 (1 extra step) + 20 (1 cross-dept move: BAR->KITCHEN) + 15 (1x peak move, NOT 2x!) = 65.0
        assertThat(metrics.breakdown().perturbationPenalty()).isEqualTo(65.0);
    }
}
