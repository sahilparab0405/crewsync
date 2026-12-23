package com.crewsync.engine.api;

import java.util.Objects;
import java.util.UUID;

public record PlanAction(
        int stepOrder,
        ChangeType changeType,
        UUID shiftId,
        UUID shiftResponsibilityId,
        UUID fromEmployeeId,
        UUID toEmployeeId,
        int deltaMinutes,
        String impactReason
) {
    public PlanAction {
        if (stepOrder <= 0) {
            throw new IllegalArgumentException("stepOrder must be positive");
        }
        Objects.requireNonNull(changeType, "changeType must not be null");
        Objects.requireNonNull(shiftId, "shiftId must not be null");
        Objects.requireNonNull(toEmployeeId, "toEmployeeId must not be null");
        Objects.requireNonNull(impactReason, "impactReason must not be null");
    }
}
