package com.crewsync.engine.explain;

import com.crewsync.engine.api.PlanAction;
import com.crewsync.engine.api.PlanType;
import com.crewsync.engine.model.EmployeeState;
import com.crewsync.engine.scoring.ScoreBreakdown;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ExplanationBuilder {

    public String badgeFor(int rankOrder, PlanType planType, int overtimeAdded) {
        if (rankOrder == 1) {
            return overtimeAdded == 0 ? "Recommended Balance" : "Best Available Plan";
        }
        if (planType == PlanType.DIRECT_REPLACEMENT) {
            return "Fewest Changes";
        }
        if (overtimeAdded == 0) {
            return "Zero Overtime";
        }
        return "Alternative Plan";
    }

    public String explain(int rankOrder,
                          PlanType planType,
                          ScoreBreakdown breakdown,
                          int overtimeAdded,
                          List<PlanAction> actions,
                          Map<UUID, EmployeeState> employees,
                          Double runnerUpScore) {
        StringBuilder sb = new StringBuilder();
        if (rankOrder == 1 && runnerUpScore != null) {
            sb.append(String.format("Recommended #1 (%.1f vs %.1f): ", breakdown.total(), runnerUpScore));
        } else {
            sb.append(String.format("Ranked #%d (%.1f pts): ", rankOrder, breakdown.total()));
        }

        switch (planType) {
            case DIRECT_REPLACEMENT -> {
                String assignee = employees.get(actions.get(0).toEmployeeId()).name();
                sb.append("Direct 1-step replacement assigns ").append(assignee).append(".");
            }
            case TWO_STEP_CASCADE -> {
                String mover = employees.get(actions.get(0).toEmployeeId()).name();
                String backfill = employees.get(actions.get(1).toEmployeeId()).name();
                sb.append("2-step cascade moves ").append(mover)
                        .append(" to cover the disrupted shift and backfills with ")
                        .append(backfill).append(".");
            }
            case DUTY_REBALANCE -> sb.append("Splits shift responsibilities across ")
                    .append(actions.stream().map(PlanAction::toEmployeeId).distinct().count())
                    .append(" already on-duty employee(s).");
        }

        if (overtimeAdded == 0) {
            sb.append(" Adds 0 overtime minutes.");
        } else {
            sb.append(" Adds ").append(overtimeAdded).append(" overtime minutes (within weekly hard cap).");
        }
        if (breakdown.perturbationPenalty() > 0) {
            sb.append(String.format(" Perturbation penalty: %.1f pts.", breakdown.perturbationPenalty()));
        }
        sb.append(String.format(" Fairness penalty: %.1f pts.", breakdown.fairnessPenalty()));
        return sb.toString();
    }
}
