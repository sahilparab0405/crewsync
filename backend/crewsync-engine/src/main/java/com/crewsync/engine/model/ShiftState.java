package com.crewsync.engine.model;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record ShiftState(
        UUID id,
        Department department,
        LocalDate shiftDate,
        Instant startAt,
        Instant endAt,
        boolean isPeak,
        UUID assignedEmployeeId,
        List<ShiftDutyState> duties
) {
    public ShiftState {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(department, "department must not be null");
        Objects.requireNonNull(shiftDate, "shiftDate must not be null");
        Objects.requireNonNull(startAt, "startAt must not be null");
        Objects.requireNonNull(endAt, "endAt must not be null");
        if (!endAt.isAfter(startAt)) {
            throw new IllegalArgumentException("endAt must be after startAt");
        }
        duties = List.copyOf(duties == null ? List.of() : duties);
    }

    public int durationMinutes() {
        return Math.toIntExact(Duration.between(startAt, endAt).toMinutes());
    }

    public boolean overlaps(ShiftState other) {
        return this.startAt.isBefore(other.endAt) && other.startAt.isBefore(this.endAt);
    }

    public Criticality highestCriticality() {
        Criticality max = Criticality.LOW;
        for (ShiftDutyState duty : duties) {
            if (duty.criticality().isHigherThan(max)) {
                max = duty.criticality();
            }
        }
        return max;
    }

    public ShiftState withAssignedEmployee(UUID employeeId) {
        List<ShiftDutyState> updatedDuties = duties.stream()
                .map(d -> d.withAssignedEmployee(employeeId))
                .toList();
        return new ShiftState(id, department, shiftDate, startAt, endAt, isPeak, employeeId, updatedDuties);
    }

    public ShiftState withDuties(List<ShiftDutyState> newDuties) {
        return new ShiftState(id, department, shiftDate, startAt, endAt, isPeak, assignedEmployeeId, newDuties);
    }
}
