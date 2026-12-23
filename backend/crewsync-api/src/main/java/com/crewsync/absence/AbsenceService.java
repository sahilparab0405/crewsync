package com.crewsync.absence;

import com.crewsync.scheduling.Shift;
import com.crewsync.scheduling.ShiftRepository;
import com.crewsync.scheduling.ShiftResponsibility;
import com.crewsync.scheduling.ShiftResponsibilityRepository;
import com.crewsync.scheduling.ShiftStatus;
import com.crewsync.settings.RestaurantSettingsRepository;
import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditService;
import com.crewsync.workforce.Employee;
import com.crewsync.workforce.EmployeeRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AbsenceService {

    private static final Set<AbsenceStatus> TERMINAL_STATUSES =
            Set.of(AbsenceStatus.RESOLVED, AbsenceStatus.CANCELLED);

    private final AbsenceRepository absenceRepository;
    private final ShiftRepository shiftRepository;
    private final ShiftResponsibilityRepository shiftResponsibilityRepository;
    private final EmployeeRepository employeeRepository;
    private final RestaurantSettingsRepository settingsRepository;
    private final AuditService auditService;
    private final Clock clock;

    public AbsenceService(AbsenceRepository absenceRepository,
                          ShiftRepository shiftRepository,
                          ShiftResponsibilityRepository shiftResponsibilityRepository,
                          EmployeeRepository employeeRepository,
                          RestaurantSettingsRepository settingsRepository,
                          AuditService auditService,
                          Clock clock) {
        this.absenceRepository = absenceRepository;
        this.shiftRepository = shiftRepository;
        this.shiftResponsibilityRepository = shiftResponsibilityRepository;
        this.employeeRepository = employeeRepository;
        this.settingsRepository = settingsRepository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<AbsenceDtos.AbsenceResponse> list(AbsenceStatus statusFilter) {
        List<Absence> absences = statusFilter == null
                ? absenceRepository.findAllByOrderByCreatedAtDesc()
                : absenceRepository.findByStatusOrderByCreatedAtDesc(statusFilter);
        return toResponsesBatched(absences);
    }

    @Transactional(readOnly = true)
    public AbsenceDtos.AbsenceResponse getById(UUID absenceId) {
        Absence absence = absenceRepository.findById(absenceId)
                .orElseThrow(() -> ApiException.notFound("Absence not found: " + absenceId));
        return toResponsesBatched(List.of(absence)).get(0);
    }

    @Transactional
    public AbsenceDtos.AbsenceResponse reportPreShiftAbsence(AbsenceDtos.ReportAbsenceRequest request,
                                                             UUID actorUserId) {
        // Acquire singleton serialization fence before mutating shift/duty status
        settingsRepository.findSingletonForUpdate()
                .orElseThrow(() -> ApiException.notFound("Restaurant settings have not been initialized."));
        Shift shift = shiftRepository.findById(request.shiftId())
                .orElseThrow(() -> ApiException.notFound("Shift not found: " + request.shiftId()));

        if (shift.getStatus() != ShiftStatus.SCHEDULED) {
            throw ApiException.businessRule(
                    "INVALID_SHIFT_STATE",
                    "Only SCHEDULED shifts can receive a pre-shift absence report (current status: "
                            + shift.getStatus() + ")."
            );
        }

        if (shift.getAssignedEmployeeId() == null || !shift.getAssignedEmployeeId().equals(request.employeeId())) {
            throw ApiException.businessRule(
                    "EMPLOYEE_NOT_ASSIGNED_TO_SHIFT",
                    "Reported absent employee is not currently assigned to this shift."
            );
        }

        if (absenceRepository.existsActiveForShift(shift.getId(), TERMINAL_STATUSES)) {
            throw ApiException.conflict(
                    "DUPLICATE_ACTIVE_ABSENCE",
                    "An active absence already exists for shift " + shift.getId() + "."
            );
        }

        Instant now = Instant.now(clock);
        Absence absence = new Absence(
                UUID.randomUUID(),
                shift.getId(),
                request.employeeId(),
                request.reasonNotes() == null ? null : request.reasonNotes().trim(),
                AbsenceStatus.OPEN,
                actorUserId,
                now
        );

        try {
            absenceRepository.saveAndFlush(absence);
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict(
                    "DUPLICATE_ACTIVE_ABSENCE",
                    "An active absence already exists for shift " + shift.getId() + "."
            );
        }

        shift.markDisrupted(now);
        shiftRepository.saveAndFlush(shift);

        List<ShiftResponsibility> duties = shiftResponsibilityRepository.findByShiftId(shift.getId());
        for (ShiftResponsibility duty : duties) {
            duty.markUncovered();
        }
        if (!duties.isEmpty()) {
            shiftResponsibilityRepository.saveAllAndFlush(duties);
        }

        AbsenceDtos.AbsenceResponse response = toResponsesBatched(List.of(absence)).get(0);
        auditService.record(actorUserId, "ABSENCE_REPORTED", "ABSENCE", absence.getId(), null, response);
        return response;
    }

    private List<AbsenceDtos.AbsenceResponse> toResponsesBatched(List<Absence> absences) {
        if (absences.isEmpty()) {
            return List.of();
        }
        Set<UUID> shiftIds = absences.stream().map(Absence::getShiftId).collect(Collectors.toSet());
        Set<UUID> empIds = absences.stream().map(Absence::getEmployeeId).collect(Collectors.toSet());

        Map<UUID, Shift> shifts = shiftRepository.findAllById(shiftIds).stream()
                .collect(Collectors.toMap(Shift::getId, Function.identity()));
        Map<UUID, String> empNames = employeeRepository.findAllById(empIds).stream()
                .collect(Collectors.toMap(Employee::getId, Employee::getFullName));

        return absences.stream()
                .map(a -> {
                    Shift s = shifts.get(a.getShiftId());
                    return new AbsenceDtos.AbsenceResponse(
                            a.getId(),
                            a.getShiftId(),
                            s == null ? null : s.getDepartment(),
                            s == null ? null : s.getShiftDate(),
                            s == null ? null : s.getStartAt(),
                            s == null ? null : s.getEndAt(),
                            a.getEmployeeId(),
                            empNames.get(a.getEmployeeId()),
                            a.getReasonNotes(),
                            a.getStatus(),
                            a.getReportedByUserId(),
                            a.getResolvedPlanId(),
                            a.getOutcomeStatus(),
                            a.getOutcomeNotes(),
                            a.getVersion(),
                            a.getCreatedAt(),
                            a.getUpdatedAt()
                    );
                })
                .toList();
    }
}
