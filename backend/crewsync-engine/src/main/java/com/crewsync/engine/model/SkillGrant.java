package com.crewsync.engine.model;

import java.time.LocalDate;
import java.util.Objects;

public record SkillGrant(
        int proficiencyLevel,
        boolean certified,
        LocalDate expiresAt
) {
    public SkillGrant {
        if (proficiencyLevel < 1 || proficiencyLevel > 3) {
            throw new IllegalArgumentException("proficiencyLevel must be between 1 and 3");
        }
    }

    public boolean isCertificationValidOn(LocalDate shiftDate) {
        Objects.requireNonNull(shiftDate, "shiftDate must not be null");
        return certified && (expiresAt == null || !expiresAt.isBefore(shiftDate));
    }
}
