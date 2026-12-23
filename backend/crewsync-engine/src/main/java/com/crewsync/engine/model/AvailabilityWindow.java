package com.crewsync.engine.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;

public record AvailabilityWindow(
        AvailabilityType type,
        DayOfWeek dayOfWeek,
        LocalDate specificDate,
        LocalTime startTime,
        LocalTime endTime
) {
    public AvailabilityWindow {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(startTime, "startTime must not be null");
        Objects.requireNonNull(endTime, "endTime must not be null");
        if (!endTime.isAfter(startTime)) {
            throw new IllegalArgumentException("endTime must be after startTime");
        }
        boolean recurring = type == AvailabilityType.RECURRING_AVAILABLE || type == AvailabilityType.RECURRING_UNAVAILABLE;
        if (recurring && (dayOfWeek == null || specificDate != null)) {
            throw new IllegalArgumentException("Recurring window requires dayOfWeek only");
        }
        if (!recurring && (specificDate == null || dayOfWeek != null)) {
            throw new IllegalArgumentException("Date window requires specificDate only");
        }
    }

    public boolean appliesTo(LocalDate date) {
        return switch (type) {
            case RECURRING_AVAILABLE, RECURRING_UNAVAILABLE -> date.getDayOfWeek() == dayOfWeek;
            case DATE_AVAILABLE, DATE_UNAVAILABLE -> date.equals(specificDate);
        };
    }
}
