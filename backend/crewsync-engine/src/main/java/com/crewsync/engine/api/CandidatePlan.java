package com.crewsync.engine.api;

import com.crewsync.engine.scoring.ScoreBreakdown;

import java.util.List;
import java.util.Objects;

public record CandidatePlan(
        int rankOrder,
        PlanType planType,
        String badgeLabel,
        double totalPenalty,
        ScoreBreakdown scoreBreakdown,
        int overtimeMinutesAdded,
        int employeesAffectedCount,
        int changesCount,
        String explanationSummary,
        List<PlanAction> actions,
        String canonicalKey
) {
    public CandidatePlan {
        Objects.requireNonNull(planType, "planType must not be null");
        Objects.requireNonNull(badgeLabel, "badgeLabel must not be null");
        Objects.requireNonNull(scoreBreakdown, "scoreBreakdown must not be null");
        Objects.requireNonNull(explanationSummary, "explanationSummary must not be null");
        Objects.requireNonNull(canonicalKey, "canonicalKey must not be null");
        actions = List.copyOf(actions);
    }
}
