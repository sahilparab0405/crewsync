package com.crewsync.engine.constraint;

import java.util.Objects;
import java.util.UUID;

public record ConstraintViolation(
        String ruleId,
        ViolationCode code,
        UUID employeeId,
        UUID shiftId,
        String message
) {
    public ConstraintViolation {
        Objects.requireNonNull(ruleId, "ruleId must not be null");
        Objects.requireNonNull(code, "code must not be null");
        Objects.requireNonNull(message, "message must not be null");
    }
}
