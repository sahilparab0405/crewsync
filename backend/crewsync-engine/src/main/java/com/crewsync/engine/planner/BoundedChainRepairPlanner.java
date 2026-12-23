package com.crewsync.engine.planner;

import com.crewsync.engine.api.CandidatePlan;
import com.crewsync.engine.api.ChangeType;
import com.crewsync.engine.api.PlanAction;
import com.crewsync.engine.api.PlanType;
import com.crewsync.engine.api.RecoveryResult;
import com.crewsync.engine.api.RunStatus;
import com.crewsync.engine.constraint.ConstraintViolation;
import com.crewsync.engine.constraint.HardConstraintChecker;
import com.crewsync.engine.constraint.ViolationCode;
import com.crewsync.engine.explain.Diagnostics;
import com.crewsync.engine.explain.ExplanationBuilder;
import com.crewsync.engine.explain.GapDiagnostics;
import com.crewsync.engine.fairness.FairnessConfig;
import com.crewsync.engine.fairness.FairnessCalculator;
import com.crewsync.engine.model.EmployeeState;
import com.crewsync.engine.model.PlanningSnapshot;
import com.crewsync.engine.model.PolicyConfig;
import com.crewsync.engine.model.ShiftDutyState;
import com.crewsync.engine.model.ShiftState;
import com.crewsync.engine.scoring.SoftScorer;
import com.crewsync.engine.scoring.SoftWeights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Deterministic bounded chain-repair planner for a single pre-shift absence.
 * Explores: (1) direct 1-step replacement, (2) on-duty duty rebalance, and
 * (3) cycle-safe 2-step cascade repair, returning up to 3 diverse feasible plans
 * or pure INFEASIBLE diagnostics.
 */
public final class BoundedChainRepairPlanner implements RecoveryPlanner {

    private final HardConstraintChecker checker;
    private final SoftScorer scorer;
    private final ExplanationBuilder explainer;

    public BoundedChainRepairPlanner() {
        this(new HardConstraintChecker(), new SoftScorer(SoftWeights.defaults(), new FairnessCalculator(FairnessConfig.defaults())), new ExplanationBuilder());
    }

    public BoundedChainRepairPlanner(HardConstraintChecker checker,
                                     SoftScorer scorer,
                                     ExplanationBuilder explainer) {
        this.checker = checker;
        this.scorer = scorer;
        this.explainer = explainer;
    }

    private record RawCandidate(
            PlanType type,
            List<PlanAction> actions,
            String canonicalKey,
            SoftScorer.ScoredMetrics metrics
    ) {}

    @Override
    public RecoveryResult plan(PlanningSnapshot snapshot) {
        long startNanos = System.nanoTime();
        PolicyConfig policy = snapshot.policy();
        long deadlineNanos = startNanos + policy.searchBudgetMs() * 1_000_000L;

        ShiftState absentShift = snapshot.absentShift();
        Map<UUID, EmployeeState> empMap = snapshot.employeesById();
        List<EmployeeState> sortedEmployees = new ArrayList<>(snapshot.employees());
        sortedEmployees.sort(Comparator.comparing(EmployeeState::id));

        Map<ViolationCode, Integer> rejectionCounts = new EnumMap<>(ViolationCode.class);
        List<String> suggestions = new ArrayList<>();
        Map<String, RawCandidate> deduped = new LinkedHashMap<>();

        int nodes = 0;
        boolean truncated = false;
        int directEvaluated = 0;

        // 1. Direct 1-step replacement
        for (EmployeeState emp : sortedEmployees) {
            if (isBudgetExhausted(nodes, policy.maxNodes(), deadlineNanos)) {
                truncated = true;
                break;
            }
            nodes++;
            directEvaluated++;
            List<ConstraintViolation> violations = checker.checkShiftAssignment(
                    emp, absentShift, snapshot.shifts(), snapshot.absentEmployeeId(), policy, null
            );
            if (violations.isEmpty()) {
                PlanAction action = new PlanAction(
                        1,
                        ChangeType.ASSIGN_SHIFT,
                        absentShift.id(),
                        null,
                        snapshot.absentEmployeeId(),
                        emp.id(),
                        absentShift.durationMinutes(),
                        "Directly covers shift " + absentShift.shiftDate() + " (" + absentShift.durationMinutes() + " min)."
                );
                addCandidate(snapshot, PlanType.DIRECT_REPLACEMENT, List.of(action), deduped);
            } else {
                ViolationCode primary = violations.get(0).code();
                rejectionCounts.merge(primary, 1, Integer::sum);
                if (violations.size() == 1 && primary == ViolationCode.INSUFFICIENT_REST) {
                    suggestions.add(emp.name() + " failed only minimum rest policy (" + violations.get(0).message() + ").");
                }
            }
        }

        // 2. On-duty duty rebalance (only if shift has duties and ALL canShareOnDuty)
        if (!truncated && !absentShift.duties().isEmpty()
                && absentShift.duties().stream().allMatch(ShiftDutyState::canShareOnDuty)) {
            List<ShiftDutyState> orderedDuties = new ArrayList<>(absentShift.duties());
            orderedDuties.sort(Comparator.comparing((ShiftDutyState d) -> d.criticality().rank()).reversed()
                    .thenComparing(ShiftDutyState::shiftResponsibilityId));
            int[] nodeBox = {nodes};
            boolean[] truncBox = {truncated};
            searchDutyRebalance(snapshot, absentShift, orderedDuties, 0, sortedEmployees,
                    new ArrayList<>(), deduped, nodeBox, truncBox, deadlineNanos);
            nodes = nodeBox[0];
            truncated = truncBox[0];
        }

        // 3. Cycle-safe 2-step cascade repair
        if (!truncated && policy.maxChainDepth() >= 2) {
            List<ShiftState> sourceCandidates = snapshot.shifts().stream()
                    .filter(s -> !s.id().equals(absentShift.id()))
                    .filter(s -> s.assignedEmployeeId() != null && !s.assignedEmployeeId().equals(snapshot.absentEmployeeId()))
                    .filter(s -> s.overlaps(absentShift))
                    .filter(s -> !s.highestCriticality().isHigherThan(absentShift.highestCriticality()))
                    .sorted(Comparator.comparingInt((ShiftState s) -> s.highestCriticality().rank())
                            .thenComparing(ShiftState::isPeak)
                            .thenComparing(ShiftState::id))
                    .limit(policy.beamWidth())
                    .toList();

            for (ShiftState sourceShift : sourceCandidates) {
                if (isBudgetExhausted(nodes, policy.maxNodes(), deadlineNanos)) {
                    truncated = true;
                    break;
                }
                EmployeeState mover = empMap.get(sourceShift.assignedEmployeeId());
                if (mover == null) {
                    continue;
                }
                // Verify mover can take absentShift when sourceShift is removed
                List<ConstraintViolation> moveViolations = checker.checkShiftAssignment(
                        mover, absentShift, snapshot.shifts(), snapshot.absentEmployeeId(), policy, sourceShift.id()
                );
                if (!moveViolations.isEmpty()) {
                    nodes++;
                    continue;
                }

                // Virtual schedule after mover shifts from sourceShift -> absentShift
                List<ShiftState> afterMove = snapshot.shifts().stream()
                        .map(s -> {
                            if (s.id().equals(absentShift.id())) {
                                return s.withAssignedEmployee(mover.id());
                            }
                            if (s.id().equals(sourceShift.id())) {
                                return s.withAssignedEmployee(null);
                            }
                            return s;
                        })
                        .toList();

                for (EmployeeState backfill : sortedEmployees) {
                    if (isBudgetExhausted(nodes, policy.maxNodes(), deadlineNanos)) {
                        truncated = true;
                        break;
                    }
                    // Cycle guard: mover cannot backfill their own vacated shift
                    if (backfill.id().equals(mover.id()) || backfill.id().equals(snapshot.absentEmployeeId())) {
                        continue;
                    }
                    nodes++;
                    List<ConstraintViolation> backfillViolations = checker.checkShiftAssignment(
                            backfill, sourceShift, afterMove, snapshot.absentEmployeeId(), policy, null
                    );
                    if (backfillViolations.isEmpty()) {
                        PlanAction step1 = new PlanAction(
                                1,
                                ChangeType.REASSIGN_SHIFT,
                                absentShift.id(),
                                null,
                                snapshot.absentEmployeeId(),
                                mover.id(),
                                absentShift.durationMinutes() - sourceShift.durationMinutes(),
                                "Moves " + mover.name() + " from " + sourceShift.department() + " shift to cover disrupted shift."
                        );
                        PlanAction step2 = new PlanAction(
                                2,
                                ChangeType.ASSIGN_SHIFT,
                                sourceShift.id(),
                                null,
                                mover.id(),
                                backfill.id(),
                                sourceShift.durationMinutes(),
                                "Backfills vacated " + sourceShift.department() + " shift with " + backfill.name() + "."
                        );
                        addCandidate(snapshot, PlanType.TWO_STEP_CASCADE, List.of(step1, step2), deduped);
                    }
                }
            }
        }

        // 4. Rank deterministically and pick up to maxPlansReturned structurally diverse plans
        List<RawCandidate> ranked = new ArrayList<>(deduped.values());
        ranked.sort(Comparator.comparingDouble((RawCandidate c) -> c.metrics().breakdown().total())
                .thenComparingInt(c -> c.actions().size())
                .thenComparingInt(c -> c.metrics().overtimeMinutesAdded())
                .thenComparing(RawCandidate::canonicalKey));

        List<RawCandidate> selected = selectDiverseTopK(ranked, policy.maxPlansReturned());
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;

        if (selected.isEmpty()) {
            buildInfeasibilitySuggestions(rejectionCounts, suggestions, truncated, nodes);
            GapDiagnostics gapDiag = new GapDiagnostics(absentShift.id(), directEvaluated, rejectionCounts, suggestions);
            return new RecoveryResult(
                    RunStatus.INFEASIBLE, RecoveryResult.ENGINE_VERSION, List.of(),
                    new Diagnostics(List.of(gapDiag)), nodes, durationMs, truncated
            );
        }

        Double runnerUpScore = selected.size() > 1 ? selected.get(1).metrics().breakdown().total() : null;
        List<CandidatePlan> plans = new ArrayList<>();
        for (int i = 0; i < selected.size(); i++) {
            RawCandidate raw = selected.get(i);
            int rank = i + 1;
            String badge = explainer.badgeFor(rank, raw.type(), raw.metrics().overtimeMinutesAdded());
            String explanation = explainer.explain(
                    rank, raw.type(), raw.metrics().breakdown(), raw.metrics().overtimeMinutesAdded(),
                    raw.actions(), empMap, rank == 1 ? runnerUpScore : null
            );
            plans.add(new CandidatePlan(
                    rank,
                    raw.type(),
                    badge,
                    raw.metrics().breakdown().total(),
                    raw.metrics().breakdown(),
                    raw.metrics().overtimeMinutesAdded(),
                    raw.metrics().employeesAffectedCount(),
                    raw.actions().size(),
                    explanation,
                    raw.actions(),
                    raw.canonicalKey()
            ));
        }

        return new RecoveryResult(
                RunStatus.FEASIBLE_PLANS_FOUND, RecoveryResult.ENGINE_VERSION, plans,
                new Diagnostics(List.of()), nodes, durationMs, truncated
        );
    }

    private void searchDutyRebalance(PlanningSnapshot snapshot,
                                     ShiftState absentShift,
                                     List<ShiftDutyState> duties,
                                     int index,
                                     List<EmployeeState> sortedEmployees,
                                     List<PlanAction> currentActions,
                                     Map<String, RawCandidate> deduped,
                                     int[] nodeBox,
                                     boolean[] truncBox,
                                     long deadlineNanos) {
        if (index == duties.size()) {
            addCandidate(snapshot, PlanType.DUTY_REBALANCE, new ArrayList<>(currentActions), deduped);
            return;
        }
        ShiftDutyState duty = duties.get(index);
        for (EmployeeState emp : sortedEmployees) {
            if (isBudgetExhausted(nodeBox[0], snapshot.policy().maxNodes(), deadlineNanos)) {
                truncBox[0] = true;
                return;
            }
            nodeBox[0]++;
            List<ConstraintViolation> violations = checker.checkDutyReassignment(
                    emp, absentShift, duty, snapshot.shifts(), snapshot.absentEmployeeId(), snapshot.policy()
            );
            if (violations.isEmpty()) {
                currentActions.add(new PlanAction(
                        index + 1,
                        ChangeType.REASSIGN_RESPONSIBILITY,
                        absentShift.id(),
                        duty.shiftResponsibilityId(),
                        snapshot.absentEmployeeId(),
                        emp.id(),
                        0,
                        "Assigns duty " + duty.name() + " to on-duty employee " + emp.name() + "."
                ));
                searchDutyRebalance(snapshot, absentShift, duties, index + 1, sortedEmployees,
                        currentActions, deduped, nodeBox, truncBox, deadlineNanos);
                currentActions.remove(currentActions.size() - 1);
                if (truncBox[0]) {
                    return;
                }
            }
        }
    }

    private void addCandidate(PlanningSnapshot snapshot,
                              PlanType type,
                              List<PlanAction> actions,
                              Map<String, RawCandidate> deduped) {
        String key = canonicalKey(type, actions);
        if (deduped.containsKey(key)) {
            return;
        }
        SoftScorer.ScoredMetrics metrics = scorer.score(snapshot, actions);
        deduped.put(key, new RawCandidate(type, actions, key, metrics));
    }

    private List<RawCandidate> selectDiverseTopK(List<RawCandidate> ranked, int k) {
        if (ranked.size() <= k) {
            return ranked;
        }
        List<RawCandidate> chosen = new ArrayList<>();
        Set<String> chosenKeys = new HashSet<>();
        Set<PlanType> seenTypes = new HashSet<>();
        Set<UUID> seenPrimaries = new HashSet<>();

        // Always keep rank #1
        RawCandidate best = ranked.get(0);
        chosen.add(best);
        chosenKeys.add(best.canonicalKey());
        seenTypes.add(best.type());
        seenPrimaries.add(best.actions().get(0).toEmployeeId());

        // Prefer structurally distinct planType or primary assignee
        for (RawCandidate cand : ranked) {
            if (chosen.size() >= k) {
                break;
            }
            if (chosenKeys.contains(cand.canonicalKey())) {
                continue;
            }
            UUID primary = cand.actions().get(0).toEmployeeId();
            if (!seenTypes.contains(cand.type()) || !seenPrimaries.contains(primary)) {
                chosen.add(cand);
                chosenKeys.add(cand.canonicalKey());
                seenTypes.add(cand.type());
                seenPrimaries.add(primary);
            }
        }

        // Fill remaining slots with next highest-ranked plans
        for (RawCandidate cand : ranked) {
            if (chosen.size() >= k) {
                break;
            }
            if (chosenKeys.add(cand.canonicalKey())) {
                chosen.add(cand);
            }
        }
        return chosen;
    }

    private void buildInfeasibilitySuggestions(Map<ViolationCode, Integer> counts,
                                               List<String> suggestions,
                                               boolean truncated,
                                               int evaluatedNodes) {
        if (truncated) {
            suggestions.add("Search stopped early after evaluating " + evaluatedNodes
                    + " node(s) due to safety guard (maxNodes/searchBudgetMs). Infeasibility is NOT proven.");
            return;
        }
        int certIssues = counts.getOrDefault(ViolationCode.CERT_MISSING, 0)
                + counts.getOrDefault(ViolationCode.CERT_EXPIRED, 0);
        if (certIssues > 0) {
            suggestions.add(certIssues + " candidate(s) lack a valid unexpired certification.");
        }
        int unavail = counts.getOrDefault(ViolationCode.EMPLOYEE_UNAVAILABLE, 0);
        if (unavail > 0) {
            suggestions.add(unavail + " candidate(s) lack strict opt-in availability covering this shift.");
        }
        if (suggestions.isEmpty()) {
            suggestions.add("No eligible employee satisfies all hard constraints (H1–H6). Review roster or availability.");
        }
    }

    private String canonicalKey(PlanType type, List<PlanAction> actions) {
        StringBuilder sb = new StringBuilder(type.name()).append(':');
        actions.stream()
                .map(a -> a.changeType() + "|" + a.shiftId() + "|" + a.shiftResponsibilityId() + "|" + a.toEmployeeId())
                .sorted()
                .forEach(s -> sb.append(s).append(';'));
        return sb.toString();
    }

    private boolean isBudgetExhausted(int nodes, int maxNodes, long deadlineNanos) {
        return nodes >= maxNodes || System.nanoTime() >= deadlineNanos;
    }
}
