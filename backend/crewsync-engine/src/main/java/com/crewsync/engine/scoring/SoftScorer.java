package com.crewsync.engine.scoring;

import com.crewsync.engine.api.ChangeType;
import com.crewsync.engine.api.PlanAction;
import com.crewsync.engine.constraint.HardConstraintChecker;
import com.crewsync.engine.fairness.FairnessCalculator;
import com.crewsync.engine.model.EmployeeState;
import com.crewsync.engine.model.PlanningSnapshot;
import com.crewsync.engine.model.ShiftState;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class SoftScorer {

    private final SoftWeights weights;
    private final FairnessCalculator fairnessCalculator;

    public SoftScorer(SoftWeights weights, FairnessCalculator fairnessCalculator) {
        this.weights = weights;
        this.fairnessCalculator = fairnessCalculator;
    }

    public SoftScorer() {
        this(SoftWeights.defaults(), new FairnessCalculator());
    }

    public record ScoredMetrics(ScoreBreakdown breakdown, int overtimeMinutesAdded, int employeesAffectedCount) {}

    public ScoredMetrics score(PlanningSnapshot snapshot, List<PlanAction> actions) {
        Map<UUID, EmployeeState> empMap = snapshot.employeesById();
        Map<UUID, ShiftState> baseShiftMap = new HashMap<>();
        for (ShiftState s : snapshot.shifts()) {
            baseShiftMap.put(s.id(), s);
        }

        ShiftState absentShift = snapshot.absentShift();
        HardConstraintChecker.IsoWeekKey targetWeek = HardConstraintChecker.isoWeekKey(absentShift.shiftDate());

        // Pre-plan weekly minutes (with absent shift removed from absent employee)
        Map<UUID, Integer> beforeWeekMinutes = new HashMap<>();
        for (ShiftState s : snapshot.shifts()) {
            if (s.assignedEmployeeId() != null && !s.id().equals(absentShift.id())
                    && HardConstraintChecker.isoWeekKey(s.shiftDate()).equals(targetWeek)) {
                beforeWeekMinutes.merge(s.assignedEmployeeId(), s.durationMinutes(), Integer::sum);
            }
        }

        // Apply shift-level assignments to compute post-plan weekly minutes
        Map<UUID, ShiftState> postShiftMap = new HashMap<>(baseShiftMap);
        int crossDeptMoves = 0;
        Set<UUID> vacatedPeakShiftIds = new HashSet<>();
        Map<UUID, Integer> addedMinutes = new HashMap<>();

        for (PlanAction action : actions) {
            ShiftState base = baseShiftMap.get(action.shiftId());
            EmployeeState toEmp = empMap.get(action.toEmployeeId());
            if (action.changeType() == ChangeType.ASSIGN_SHIFT || action.changeType() == ChangeType.REASSIGN_SHIFT) {
                postShiftMap.put(base.id(), base.withAssignedEmployee(toEmp.id()));
                if (toEmp.department() != base.department()) {
                    crossDeptMoves++;
                }
            }
            if (action.deltaMinutes() > 0) {
                addedMinutes.merge(toEmp.id(), action.deltaMinutes(), Integer::sum);
            }
            if (action.fromEmployeeId() != null && action.changeType() == ChangeType.REASSIGN_SHIFT
                    && !action.shiftId().equals(absentShift.id()) && base.isPeak()) {
                vacatedPeakShiftIds.add(base.id());
            }
        }

        // Deduplicated peak-shift tracking: each vacated overlapping peak shift is counted at most once
        for (PlanAction step : actions) {
            if (step.changeType() == ChangeType.REASSIGN_SHIFT && step.shiftId().equals(absentShift.id())) {
                UUID moverId = step.toEmployeeId();
                for (ShiftState s : baseShiftMap.values()) {
                    if (!s.id().equals(absentShift.id()) && moverId.equals(s.assignedEmployeeId())
                            && s.overlaps(absentShift) && s.isPeak()) {
                        vacatedPeakShiftIds.add(s.id());
                    }
                }
            }
        }
        int peakMoves = vacatedPeakShiftIds.size();

        Map<UUID, Integer> afterWeekMinutes = new HashMap<>();
        for (ShiftState s : postShiftMap.values()) {
            if (s.assignedEmployeeId() != null && HardConstraintChecker.isoWeekKey(s.shiftDate()).equals(targetWeek)) {
                afterWeekMinutes.merge(s.assignedEmployeeId(), s.durationMinutes(), Integer::sum);
            }
        }

        int threshold = snapshot.policy().overtimeThresholdWeeklyMinutes();
        int overtimeAdded = 0;
        for (UUID empId : addedMinutes.keySet()) {
            int beforeOt = Math.max(0, beforeWeekMinutes.getOrDefault(empId, 0) - threshold);
            int afterOt = Math.max(0, afterWeekMinutes.getOrDefault(empId, 0) - threshold);
            overtimeAdded += Math.max(0, afterOt - beforeOt);
        }

        int extraSteps = Math.max(0, actions.size() - 1);
        double overtimePenalty = ScoreBreakdown.round3(overtimeAdded * weights.overtimeMinuteWeight());
        double perturbationPenalty = ScoreBreakdown.round3(
                extraSteps * weights.extraStepPenalty()
                        + crossDeptMoves * weights.crossDeptMovePenalty()
                        + peakMoves * weights.peakMovePenalty()
        );
        double fairnessPenalty = ScoreBreakdown.round3(
                fairnessCalculator.calculatePenalty(snapshot.employees(), afterWeekMinutes, addedMinutes, snapshot.policy())
        );

        long distinctEmployees = actions.stream().map(PlanAction::toEmployeeId).distinct().count();
        return new ScoredMetrics(
                new ScoreBreakdown(overtimePenalty, perturbationPenalty, fairnessPenalty),
                overtimeAdded,
                Math.toIntExact(distinctEmployees)
        );
    }
}
