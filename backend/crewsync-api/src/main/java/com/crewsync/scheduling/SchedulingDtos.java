package com.crewsync.scheduling;

import com.crewsync.workforce.Criticality;
import com.crewsync.workforce.Department;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class SchedulingDtos {

    private SchedulingDtos() {}

    public record ShiftResponsibilityResponse(
            UUID id,
            UUID responsibilityId,
            String responsibilityCode,
            String responsibilityName,
            Criticality criticality,
            UUID assignedEmployeeId,
            String assignedEmployeeName,
            CoverageStatus coverageStatus
    ) {}

    public record ShiftResponse(
            UUID id,
            Department department,
            LocalDate shiftDate,
            Instant startAt,
            Instant endAt,
            UUID assignedEmployeeId,
            String assignedEmployeeName,
            ShiftStatus status,
            boolean isPeakShift,
            int version,
            Instant createdAt,
            Instant updatedAt,
            List<ShiftResponsibilityResponse> responsibilities
    ) {}

    public record CreateShiftRequest(
            @NotNull Department department,
            @NotNull Instant startAt,
            @NotNull Instant endAt,
            UUID assignedEmployeeId,
            boolean isPeakShift,
            List<UUID> responsibilityIds
    ) {}

    public record UpdateShiftRequest(
            @NotNull Department department,
            @NotNull Instant startAt,
            @NotNull Instant endAt,
            UUID assignedEmployeeId,
            boolean isPeakShift,
            List<UUID> responsibilityIds,
            @NotNull @Min(0) Integer expectedVersion
    ) {}
}
