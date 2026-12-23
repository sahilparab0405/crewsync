package com.crewsync.engine.model;

import java.util.Objects;
import java.util.UUID;

public record ShiftDutyState(
        UUID shiftResponsibilityId,
        UUID responsibilityId,
        String name,
        Criticality criticality,
        UUID requiredSkillId,
        int minProficiency,
        boolean requiresCertification,
        boolean canShareOnDuty,
        UUID assignedEmployeeId
) {
    public ShiftDutyState {
        Objects.requireNonNull(shiftResponsibilityId, "shiftResponsibilityId must not be null");
        Objects.requireNonNull(responsibilityId, "responsibilityId must not be null");
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(criticality, "criticality must not be null");
        if (minProficiency < 1 || minProficiency > 3) {
            throw new IllegalArgumentException("minProficiency must be between 1 and 3");
        }
    }

    public ShiftDutyState withAssignedEmployee(UUID employeeId) {
        return new ShiftDutyState(
                shiftResponsibilityId,
                responsibilityId,
                name,
                criticality,
                requiredSkillId,
                minProficiency,
                requiresCertification,
                canShareOnDuty,
                employeeId
        );
    }
}
