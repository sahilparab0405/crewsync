package com.crewsync.engine.explain;

import com.crewsync.engine.constraint.ViolationCode;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record GapDiagnostics(
        UUID shiftId,
        int candidatesEvaluated,
        Map<ViolationCode, Integer> rejectionCounts,
        List<String> suggestedActions
) {
    public GapDiagnostics {
        rejectionCounts = Map.copyOf(rejectionCounts == null ? Map.of() : rejectionCounts);
        suggestedActions = List.copyOf(suggestedActions == null ? List.of() : suggestedActions);
    }
}
