package com.crewsync.workforce;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class WorkforceDtos {

    private WorkforceDtos() {}

    // --- Skills ---
    public record SkillResponse(UUID id, String code, String name, boolean isCertification) {
        public static SkillResponse from(Skill s) {
            return new SkillResponse(s.getId(), s.getCode(), s.getName(), s.isCertification());
        }
    }

    public record CreateSkillRequest(
            @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Z0-9_]+$", message = "Code must use uppercase letters, digits, or underscores.")
            String code,
            @NotBlank @Size(max = 80) String name,
            boolean isCertification
    ) {}

    // --- Responsibilities ---
    public record ResponsibilityResponse(
            UUID id,
            String code,
            String name,
            Department department,
            Criticality criticality,
            UUID requiredSkillId,
            String requiredSkillCode,
            short minProficiency,
            boolean requiresCertification,
            boolean canShareOnDuty
    ) {
        public static ResponsibilityResponse from(Responsibility r, String skillCode) {
            return new ResponsibilityResponse(
                    r.getId(),
                    r.getCode(),
                    r.getName(),
                    r.getDepartment(),
                    r.getCriticality(),
                    r.getRequiredSkillId(),
                    skillCode,
                    r.getMinProficiency(),
                    r.isRequiresCertification(),
                    r.isCanShareOnDuty()
            );
        }
    }

    public record CreateResponsibilityRequest(
            @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Z0-9_]+$", message = "Code must use uppercase letters, digits, or underscores.")
            String code,
            @NotBlank @Size(max = 100) String name,
            @NotNull Department department,
            @NotNull Criticality criticality,
            UUID requiredSkillId,
            @Min(1) @Max(3) short minProficiency,
            boolean requiresCertification,
            boolean canShareOnDuty
    ) {}

    // --- Employee Skills ---
    public record EmployeeSkillResponse(
            UUID skillId,
            String skillCode,
            String skillName,
            boolean isCertification,
            short proficiencyLevel,
            boolean certified,
            LocalDate expiresAt
    ) {}

    public record EmployeeSkillGrantRequest(
            @NotNull UUID skillId,
            @Min(1) @Max(3) short proficiencyLevel,
            boolean certified,
            LocalDate expiresAt
    ) {}

    public record UpsertEmployeeSkillsRequest(
            @NotEmpty List<@Valid EmployeeSkillGrantRequest> skills
    ) {}

    // --- Employees ---
    public record EmployeeResponse(
            UUID id,
            String employeeCode,
            String fullName,
            Department department,
            int targetWeeklyMinutes,
            Integer maxWeeklyMinutesOverride,
            boolean active,
            int version,
            Instant createdAt,
            Instant updatedAt,
            List<EmployeeSkillResponse> skills
    ) {
        public static EmployeeResponse from(Employee e, List<EmployeeSkillResponse> skills) {
            return new EmployeeResponse(
                    e.getId(),
                    e.getEmployeeCode(),
                    e.getFullName(),
                    e.getDepartment(),
                    e.getTargetWeeklyMinutes(),
                    e.getMaxWeeklyMinutesOverride(),
                    e.isActive(),
                    e.getVersion(),
                    e.getCreatedAt(),
                    e.getUpdatedAt(),
                    skills
            );
        }
    }

    public record CreateEmployeeRequest(
            @NotBlank @Size(max = 24) @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "Employee code may contain letters, digits, '-' or '_'.")
            String employeeCode,
            @NotBlank @Size(max = 120) String fullName,
            @NotNull Department department,
            @Min(60) @Max(3600) int targetWeeklyMinutes,
            @Min(60) @Max(3600) Integer maxWeeklyMinutesOverride,
            boolean active
    ) {}

    public record UpdateEmployeeRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotNull Department department,
            @Min(60) @Max(3600) int targetWeeklyMinutes,
            @Min(60) @Max(3600) Integer maxWeeklyMinutesOverride,
            boolean active,
            @NotNull @Min(0) Integer expectedVersion
    ) {}

    // --- Availability ---
    public record AvailabilityWindowResponse(
            UUID id,
            UUID employeeId,
            AvailabilityType windowType,
            Short dayOfWeek,
            LocalDate specificDate,
            LocalTime startTime,
            LocalTime endTime,
            String notes
    ) {
        public static AvailabilityWindowResponse from(EmployeeAvailability w) {
            return new AvailabilityWindowResponse(
                    w.getId(),
                    w.getEmployeeId(),
                    w.getWindowType(),
                    w.getDayOfWeek(),
                    w.getSpecificDate(),
                    w.getStartTime(),
                    w.getEndTime(),
                    w.getNotes()
            );
        }
    }

    public record CreateAvailabilityRequest(
            @NotNull AvailabilityType windowType,
            @Min(1) @Max(7) Short dayOfWeek,
            LocalDate specificDate,
            @NotNull LocalTime startTime,
            @NotNull LocalTime endTime,
            @Size(max = 200) String notes
    ) {}
}
