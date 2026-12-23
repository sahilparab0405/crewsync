package com.crewsync.scheduling;

import com.crewsync.settings.RestaurantSettings;
import com.crewsync.settings.RestaurantSettingsRepository;
import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditService;
import com.crewsync.workforce.Department;
import com.crewsync.workforce.Employee;
import com.crewsync.workforce.EmployeeRepository;
import com.crewsync.workforce.Responsibility;
import com.crewsync.workforce.ResponsibilityRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SchedulingService {

    private static final Duration MAX_SHIFT_DURATION = Duration.ofHours(16);

    private final ShiftRepository shiftRepository;
    private final ShiftResponsibilityRepository shiftResponsibilityRepository;
    private final EmployeeRepository employeeRepository;
    private final ResponsibilityRepository responsibilityRepository;
    private final RestaurantSettingsRepository settingsRepository;
    private final AuditService auditService;
    private final Clock clock;

    public SchedulingService(ShiftRepository shiftRepository,
                             ShiftResponsibilityRepository shiftResponsibilityRepository,
                             EmployeeRepository employeeRepository,
                             ResponsibilityRepository responsibilityRepository,
                             RestaurantSettingsRepository settingsRepository,
                             AuditService auditService,
                             Clock clock) {
        this.shiftRepository = shiftRepository;
        this.shiftResponsibilityRepository = shiftResponsibilityRepository;
        this.employeeRepository = employeeRepository;
        this.responsibilityRepository = responsibilityRepository;
        this.settingsRepository = settingsRepository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<SchedulingDtos.ShiftResponse> list(LocalDate from,
                                                   LocalDate to,
                                                   Department department,
                                                   UUID employeeFilter) {
        ZoneId zoneId = resolveZoneId();
        LocalDate today = LocalDate.now(clock.withZone(zoneId));
        LocalDate fromDate = from != null ? from : today.minusDays(7);
        LocalDate toDate = to != null ? to : today.plusDays(14);
        if (toDate.isBefore(fromDate)) {
            throw ApiException.businessRule("INVALID_TIME_WINDOW", "'to' date must not be before 'from' date.");
        }
        List<Shift> shifts = shiftRepository.findByFilters(fromDate, toDate, department, employeeFilter);
        return toResponsesBatched(shifts);
    }

    @Transactional(readOnly = true)
    public SchedulingDtos.ShiftResponse getById(UUID shiftId) {
        Shift shift = shiftRepository.findById(shiftId)
                .orElseThrow(() -> ApiException.notFound("Shift not found: " + shiftId));
        return toResponsesBatched(List.of(shift)).get(0);
    }

    @Transactional
    public SchedulingDtos.ShiftResponse create(SchedulingDtos.CreateShiftRequest request, UUID actorUserId) {
        ZoneId zoneId = lockSnapshotFenceAndZoneId();
        validateTimeWindow(request.startAt(), request.endAt());
        LocalDate shiftDate = request.startAt().atZone(zoneId).toLocalDate();

        if (request.assignedEmployeeId() != null) {
            validateAssignableEmployee(request.assignedEmployeeId());
            assertNoOverlap(request.assignedEmployeeId(), request.startAt(), request.endAt(), null);
        }

        List<UUID> responsibilityIds = normalizeAndValidateResponsibilities(request.responsibilityIds());

        Instant now = Instant.now(clock);
        Shift shift = new Shift(
                UUID.randomUUID(),
                request.department(),
                shiftDate,
                request.startAt(),
                request.endAt(),
                request.assignedEmployeeId(),
                ShiftStatus.SCHEDULED,
                request.isPeakShift(),
                now
        );

        try {
            shiftRepository.saveAndFlush(shift);
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.businessRule(
                    "SHIFT_OVERLAP",
                    "Shift overlaps an existing active shift for the assigned employee."
            );
        }

        List<ShiftResponsibility> duties = new ArrayList<>();
        CoverageStatus initialCoverage = request.assignedEmployeeId() != null
                ? CoverageStatus.COVERED
                : CoverageStatus.UNCOVERED;
        for (UUID respId : responsibilityIds) {
            duties.add(new ShiftResponsibility(
                    UUID.randomUUID(),
                    shift.getId(),
                    respId,
                    request.assignedEmployeeId(),
                    initialCoverage
            ));
        }
        if (!duties.isEmpty()) {
            shiftResponsibilityRepository.saveAllAndFlush(duties);
        }

        SchedulingDtos.ShiftResponse response = toResponsesBatched(List.of(shift)).get(0);
        auditService.record(actorUserId, "SHIFT_CREATED", "SHIFT", shift.getId(), null, response);
        return response;
    }

    @Transactional
    public SchedulingDtos.ShiftResponse update(UUID shiftId,
                                               SchedulingDtos.UpdateShiftRequest request,
                                               UUID actorUserId) {
        ZoneId zoneId = lockSnapshotFenceAndZoneId();
        Shift shift = shiftRepository.findById(shiftId)
                .orElseThrow(() -> ApiException.notFound("Shift not found: " + shiftId));

        if (!request.expectedVersion().equals(shift.getVersion())) {
            throw ApiException.conflict(
                    "OPTIMISTIC_LOCK_CONFLICT",
                    "Shift was modified by another request. Expected version " + request.expectedVersion()
                            + " but current version is " + shift.getVersion() + "."
            );
        }
        if (shift.getStatus() == ShiftStatus.CANCELLED) {
            throw ApiException.businessRule("INVALID_SHIFT_STATE", "Cancelled shifts cannot be edited.");
        }

        validateTimeWindow(request.startAt(), request.endAt());
        LocalDate shiftDate = request.startAt().atZone(zoneId).toLocalDate();

        if (request.assignedEmployeeId() != null) {
            validateAssignableEmployee(request.assignedEmployeeId());
            assertNoOverlap(request.assignedEmployeeId(), request.startAt(), request.endAt(), shiftId);
        }

        SchedulingDtos.ShiftResponse before = toResponsesBatched(List.of(shift)).get(0);
        shift.update(
                request.department(),
                shiftDate,
                request.startAt(),
                request.endAt(),
                request.assignedEmployeeId(),
                request.isPeakShift(),
                Instant.now(clock)
        );

        try {
            shiftRepository.saveAndFlush(shift);
        } catch (ObjectOptimisticLockingFailureException ex) {
            throw ApiException.conflict("OPTIMISTIC_LOCK_CONFLICT", "Shift was concurrently updated. Reload and retry.");
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.businessRule(
                    "SHIFT_OVERLAP",
                    "Shift overlaps an existing active shift for the assigned employee."
            );
        }

        if (request.responsibilityIds() != null) {
            syncResponsibilities(shift, request.responsibilityIds());
        }

        SchedulingDtos.ShiftResponse after = toResponsesBatched(List.of(shift)).get(0);
        auditService.record(actorUserId, "SHIFT_UPDATED", "SHIFT", shift.getId(), before, after);
        return after;
    }

    @Transactional
    public SchedulingDtos.ShiftResponse cancel(UUID shiftId, UUID actorUserId) {
        lockSnapshotFenceAndZoneId();
        Shift shift = shiftRepository.findById(shiftId)
                .orElseThrow(() -> ApiException.notFound("Shift not found: " + shiftId));
        if (shift.getStatus() == ShiftStatus.CANCELLED) {
            return toResponsesBatched(List.of(shift)).get(0);
        }
        SchedulingDtos.ShiftResponse before = toResponsesBatched(List.of(shift)).get(0);
        shift.cancel(Instant.now(clock));
        shiftRepository.saveAndFlush(shift);

        List<ShiftResponsibility> duties = shiftResponsibilityRepository.findByShiftId(shiftId);
        for (ShiftResponsibility duty : duties) {
            duty.markUncovered();
        }
        if (!duties.isEmpty()) {
            shiftResponsibilityRepository.saveAllAndFlush(duties);
        }

        SchedulingDtos.ShiftResponse after = toResponsesBatched(List.of(shift)).get(0);
        auditService.record(actorUserId, "SHIFT_CANCELLED", "SHIFT", shift.getId(), before, after);
        return after;
    }

    private void syncResponsibilities(Shift shift, List<UUID> requestedIds) {
        List<UUID> normalized = normalizeAndValidateResponsibilities(requestedIds);
        List<ShiftResponsibility> existing = shiftResponsibilityRepository.findByShiftId(shift.getId());
        Map<UUID, ShiftResponsibility> existingByRespId = existing.stream()
                .collect(Collectors.toMap(ShiftResponsibility::getResponsibilityId, Function.identity()));
        Set<UUID> keepSet = new HashSet<>(normalized);

        List<ShiftResponsibility> toDelete = existing.stream()
                .filter(sr -> !keepSet.contains(sr.getResponsibilityId()))
                .toList();
        if (!toDelete.isEmpty()) {
            shiftResponsibilityRepository.deleteAll(toDelete);
        }

        List<ShiftResponsibility> toSave = new ArrayList<>();
        CoverageStatus coverage = shift.getAssignedEmployeeId() != null
                ? CoverageStatus.COVERED
                : CoverageStatus.UNCOVERED;
        for (UUID respId : normalized) {
            if (!existingByRespId.containsKey(respId)) {
                toSave.add(new ShiftResponsibility(
                        UUID.randomUUID(),
                        shift.getId(),
                        respId,
                        shift.getAssignedEmployeeId(),
                        coverage
                ));
            }
        }
        if (!toSave.isEmpty()) {
            shiftResponsibilityRepository.saveAllAndFlush(toSave);
        }
    }

    private void validateTimeWindow(Instant startAt, Instant endAt) {
        if (!endAt.isAfter(startAt)) {
            throw ApiException.businessRule("INVALID_TIME_WINDOW", "Shift endAt must be strictly after startAt.");
        }
        Duration duration = Duration.between(startAt, endAt);
        if (duration.compareTo(MAX_SHIFT_DURATION) > 0) {
            throw ApiException.businessRule(
                    "INVALID_TIME_WINDOW",
                    "Shift duration cannot exceed 16 hours (960 minutes)."
            );
        }
    }

    private void validateAssignableEmployee(UUID employeeId) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> ApiException.notFound("Employee not found: " + employeeId));
        if (!employee.isActive()) {
            throw ApiException.businessRule(
                    "EMPLOYEE_INACTIVE",
                    "Inactive employee '" + employee.getFullName() + "' cannot be assigned to a shift."
            );
        }
    }

    private void assertNoOverlap(UUID employeeId, Instant startAt, Instant endAt, UUID excludeShiftId) {
        List<Shift> overlapping = shiftRepository.findOverlappingActiveShifts(employeeId, startAt, endAt, excludeShiftId);
        if (!overlapping.isEmpty()) {
            throw ApiException.businessRule(
                    "SHIFT_OVERLAP",
                    "Employee already has an overlapping active shift during this time window."
            );
        }
    }

    private List<UUID> normalizeAndValidateResponsibilities(List<UUID> responsibilityIds) {
        if (responsibilityIds == null || responsibilityIds.isEmpty()) {
            return List.of();
        }
        Set<UUID> unique = new HashSet<>();
        for (UUID id : responsibilityIds) {
            if (id == null) {
                throw ApiException.businessRule("INVALID_RESPONSIBILITY", "Responsibility ID cannot be null.");
            }
            if (!unique.add(id)) {
                throw ApiException.businessRule(
                        "DUPLICATE_RESPONSIBILITY",
                        "Duplicate responsibilityId in shift request: " + id
                );
            }
        }
        Map<UUID, Responsibility> found = responsibilityRepository.findAllById(unique).stream()
                .collect(Collectors.toMap(Responsibility::getId, Function.identity()));
        for (UUID id : unique) {
            if (!found.containsKey(id)) {
                throw ApiException.notFound("Responsibility not found: " + id);
            }
        }
        return new ArrayList<>(responsibilityIds);
    }

    private ZoneId lockSnapshotFenceAndZoneId() {
        RestaurantSettings settings = settingsRepository.findSingletonForUpdate()
                .orElseThrow(() -> ApiException.notFound("Restaurant settings have not been initialized."));
        return ZoneId.of(settings.getTimezone());
    }

    private ZoneId resolveZoneId() {
        return settingsRepository.findById(RestaurantSettings.SINGLETON_ID)
                .map(s -> ZoneId.of(s.getTimezone()))
                .orElse(ZoneId.of("Asia/Kolkata"));
    }

    private List<SchedulingDtos.ShiftResponse> toResponsesBatched(List<Shift> shifts) {
        if (shifts.isEmpty()) {
            return List.of();
        }
        List<UUID> shiftIds = shifts.stream().map(Shift::getId).toList();
        List<ShiftResponsibility> allDuties = shiftResponsibilityRepository.findByShiftIdIn(shiftIds);

        Set<UUID> empIds = new HashSet<>();
        Set<UUID> respIds = new HashSet<>();
        for (Shift s : shifts) {
            if (s.getAssignedEmployeeId() != null) empIds.add(s.getAssignedEmployeeId());
        }
        for (ShiftResponsibility sr : allDuties) {
            respIds.add(sr.getResponsibilityId());
            if (sr.getAssignedEmployeeId() != null) empIds.add(sr.getAssignedEmployeeId());
        }

        Map<UUID, String> empNames = empIds.isEmpty()
                ? Map.of()
                : employeeRepository.findAllById(empIds).stream()
                        .collect(Collectors.toMap(Employee::getId, Employee::getFullName));
        Map<UUID, Responsibility> respById = respIds.isEmpty()
                ? Map.of()
                : responsibilityRepository.findAllById(respIds).stream()
                        .collect(Collectors.toMap(Responsibility::getId, Function.identity()));

        Map<UUID, List<SchedulingDtos.ShiftResponsibilityResponse>> dutiesByShift = new HashMap<>();
        for (ShiftResponsibility sr : allDuties) {
            Responsibility r = respById.get(sr.getResponsibilityId());
            if (r == null) continue;
            dutiesByShift
                    .computeIfAbsent(sr.getShiftId(), ignored -> new ArrayList<>())
                    .add(new SchedulingDtos.ShiftResponsibilityResponse(
                            sr.getId(),
                            sr.getResponsibilityId(),
                            r.getCode(),
                            r.getName(),
                            r.getCriticality(),
                            sr.getAssignedEmployeeId(),
                            sr.getAssignedEmployeeId() == null ? null : empNames.get(sr.getAssignedEmployeeId()),
                            sr.getCoverageStatus()
                    ));
        }

        return shifts.stream()
                .map(s -> new SchedulingDtos.ShiftResponse(
                        s.getId(),
                        s.getDepartment(),
                        s.getShiftDate(),
                        s.getStartAt(),
                        s.getEndAt(),
                        s.getAssignedEmployeeId(),
                        s.getAssignedEmployeeId() == null ? null : empNames.get(s.getAssignedEmployeeId()),
                        s.getStatus(),
                        s.isPeakShift(),
                        s.getVersion(),
                        s.getCreatedAt(),
                        s.getUpdatedAt(),
                        dutiesByShift.getOrDefault(s.getId(), List.of())
                ))
                .toList();
    }
}
