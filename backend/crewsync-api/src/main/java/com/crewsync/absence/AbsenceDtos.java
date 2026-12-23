package com.crewsync.absence;

import com.crewsync.workforce.Department;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class AbsenceDtos {

    private AbsenceDtos() {}

    public record ReportAbsenceRequest(
            @NotNull UUID shiftId,
            @NotNull UUID employeeId,
            @Size(max = 400) String reasonNotes
    ) {}

    public record AbsenceResponse(
            UUID id,
            UUID shiftId,
            Department shiftDepartment,
            LocalDate shiftDate,
            Instant shiftStartAt,
            Instant shiftEndAt,
            UUID employeeId,
            String employeeName,
            String reasonNotes,
            AbsenceStatus status,
            UUID reportedByUserId,
            UUID resolvedPlanId,
            OutcomeStatus outcomeStatus,
            String outcomeNotes,
            int version,
            Instant createdAt,
            Instant updatedAt
    ) {}
}
