package com.crewsync.engine.model;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record EmployeeState(
        UUID id,
        String name,
        Department department,
        boolean active,
        int targetWeeklyMinutes,
        Integer maxWeeklyMinutesOverride,
        Map<UUID, SkillGrant> skills,
        List<AvailabilityWindow> availabilityWindows,
        int extraMinutesLookback
) {
    public EmployeeState {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(department, "department must not be null");
        if (targetWeeklyMinutes <= 0) {
            throw new IllegalArgumentException("targetWeeklyMinutes must be positive");
        }
        skills = Map.copyOf(skills == null ? Map.of() : skills);
        availabilityWindows = List.copyOf(availabilityWindows == null ? List.of() : availabilityWindows);
    }

    public int effectiveMaxWeeklyMinutes(int policyMaxWeeklyMinutes) {
        return maxWeeklyMinutesOverride != null ? maxWeeklyMinutesOverride : policyMaxWeeklyMinutes;
    }
}
