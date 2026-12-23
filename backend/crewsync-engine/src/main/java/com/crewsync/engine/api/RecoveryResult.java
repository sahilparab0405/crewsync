package com.crewsync.engine.api;

import com.crewsync.engine.explain.Diagnostics;

import java.util.List;
import java.util.Objects;

public record RecoveryResult(
        RunStatus status,
        String engineVersion,
        List<CandidatePlan> plans,
        Diagnostics diagnostics,
        int evaluatedNodes,
        long durationMs,
        boolean truncatedBySafetyGuard
) {
    public static final String ENGINE_VERSION = "1.0.0";

    public RecoveryResult {
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(engineVersion, "engineVersion must not be null");
        Objects.requireNonNull(diagnostics, "diagnostics must not be null");
        plans = List.copyOf(plans == null ? List.of() : plans);
    }

    /**
     * Returns true ONLY when the search finished without hitting maxNodes or searchBudgetMs
     * and proved zero valid full-coverage plans exist.
     */
    public boolean isProvenInfeasible() {
        return status == RunStatus.INFEASIBLE && !truncatedBySafetyGuard;
    }
}
