package com.crewsync.recovery;

import com.crewsync.absence.Absence;
import com.crewsync.engine.model.AvailabilityType;
import com.crewsync.engine.model.AvailabilityWindow;
import com.crewsync.engine.model.Criticality;
import com.crewsync.engine.model.Department;
import com.crewsync.engine.model.EmployeeState;
import com.crewsync.engine.model.PlanningSnapshot;
import com.crewsync.engine.model.PolicyConfig;
import com.crewsync.engine.model.ShiftDutyState;
import com.crewsync.engine.model.ShiftState;
import com.crewsync.engine.model.SkillGrant;
import com.crewsync.scheduling.Shift;
import com.crewsync.scheduling.ShiftRepository;
import com.crewsync.scheduling.ShiftResponsibility;
import com.crewsync.scheduling.ShiftResponsibilityRepository;
import com.crewsync.seed.WorkloadLedger;
import com.crewsync.seed.WorkloadLedgerRepository;
import com.crewsync.settings.RestaurantSettings;
import com.crewsync.settings.RestaurantSettingsRepository;
import com.crewsync.shared.ApiException;
import com.crewsync.workforce.Employee;
import com.crewsync.workforce.EmployeeAvailability;
import com.crewsync.workforce.EmployeeAvailabilityRepository;
import com.crewsync.workforce.EmployeeRepository;
import com.crewsync.workforce.EmployeeSkill;
import com.crewsync.workforce.EmployeeSkillRepository;
import com.crewsync.workforce.Responsibility;
import com.crewsync.workforce.ResponsibilityRepository;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Maps persisted PostgreSQL records into an immutable pure-Java {@link PlanningSnapshot}
 * using batched queries (zero N+1) and computes its canonical SHA-256 hash.
 */
@Component
public class SnapshotMapper {

    public record MappedSnapshot(
            PlanningSnapshot snapshot,
            String snapshotHash,
            RestaurantSettings settings,
            Map<UUID, Integer> employeeVersions,
            Map<UUID, Integer> shiftVersions,
            Map<UUID, Shift> shiftsById
    ) {}

    private final RestaurantSettingsRepository settingsRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeSkillRepository employeeSkillRepository;
    private final EmployeeAvailabilityRepository availabilityRepository;
    private final ShiftRepository shiftRepository;
    private final ShiftResponsibilityRepository shiftResponsibilityRepository;
    private final ResponsibilityRepository responsibilityRepository;
    private final WorkloadLedgerRepository workloadLedgerRepository;

    public SnapshotMapper(RestaurantSettingsRepository settingsRepository,
                          EmployeeRepository employeeRepository,
                          EmployeeSkillRepository employeeSkillRepository,
                          EmployeeAvailabilityRepository availabilityRepository,
                          ShiftRepository shiftRepository,
                          ShiftResponsibilityRepository shiftResponsibilityRepository,
                          ResponsibilityRepository responsibilityRepository,
                          WorkloadLedgerRepository workloadLedgerRepository) {
        this.settingsRepository = settingsRepository;
        this.employeeRepository = employeeRepository;
        this.employeeSkillRepository = employeeSkillRepository;
        this.availabilityRepository = availabilityRepository;
        this.shiftRepository = shiftRepository;
        this.shiftResponsibilityRepository = shiftResponsibilityRepository;
        this.responsibilityRepository = responsibilityRepository;
        this.workloadLedgerRepository = workloadLedgerRepository;
    }

    public MappedSnapshot buildForAbsence(Absence absence) {
        RestaurantSettings settings = settingsRepository.findById(RestaurantSettings.SINGLETON_ID)
                .orElseThrow(() -> ApiException.notFound("Restaurant settings have not been initialized."));
        Shift absentShiftEntity = shiftRepository.findById(absence.getShiftId())
                .orElseThrow(() -> ApiException.notFound("Disrupted shift not found: " + absence.getShiftId()));

        ZoneId zoneId = ZoneId.of(settings.getTimezone());
        PolicyConfig policy = new PolicyConfig(
                zoneId,
                settings.getMinRestMinutes(),
                settings.getMaxDailyMinutes(),
                settings.getMaxWeeklyMinutes(),
                settings.getOvertimeThresholdWeeklyMinutes(),
                settings.getFairnessLookbackDays(),
                settings.getMaxChainDepth(),
                PolicyConfig.DEFAULT_SEARCH_BUDGET_MS,
                PolicyConfig.DEFAULT_MAX_NODES,
                PolicyConfig.DEFAULT_BEAM_WIDTH,
                PolicyConfig.DEFAULT_MAX_PLANS
        );

        LocalDate targetDate = absentShiftEntity.getShiftDate();
        LocalDate weekStart = targetDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate weekEnd = targetDate.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        // Include ±1 day around the ISO week for overnight shifts and minimum-rest boundary checks
        LocalDate shiftWindowStart = weekStart.minusDays(1);
        LocalDate shiftWindowEnd = weekEnd.plusDays(1);

        // Strictly prior lookback window: historical ledger rows NEVER overlap target-week shifts
        LocalDate lookbackStart = targetDate.minusDays(settings.getFairnessLookbackDays());
        LocalDate lookbackEnd = targetDate.minusDays(1);

        List<Employee> employees = employeeRepository.findAllByOrderByEmployeeCodeAsc();
        List<UUID> employeeIds = employees.stream().map(Employee::getId).toList();

        List<EmployeeSkill> allSkills = employeeIds.isEmpty()
                ? List.of() : employeeSkillRepository.findByIdEmployeeIdIn(employeeIds);
        List<EmployeeAvailability> allAvail = employeeIds.isEmpty()
                ? List.of() : availabilityRepository.findByEmployeeIdIn(employeeIds);

        List<Shift> shifts = shiftRepository.findActiveInDateWindow(shiftWindowStart, shiftWindowEnd);
        boolean containsAbsentShift = shifts.stream().anyMatch(s -> s.getId().equals(absentShiftEntity.getId()));
        if (!containsAbsentShift) {
            throw ApiException.businessRule(
                    "INVALID_SHIFT_STATE",
                    "Disrupted shift is no longer active for recovery planning."
            );
        }

        List<UUID> shiftIds = shifts.stream().map(Shift::getId).toList();
        List<ShiftResponsibility> allDuties = shiftIds.isEmpty()
                ? List.of() : shiftResponsibilityRepository.findByShiftIdIn(shiftIds);
        Map<UUID, Responsibility> respById = responsibilityRepository.findAll().stream()
                .collect(Collectors.toMap(Responsibility::getId, Function.identity()));

        List<WorkloadLedger> ledgerRows = workloadLedgerRepository.findByEventDateBetween(lookbackStart, lookbackEnd);
        Map<UUID, Integer> extraByEmployee = new HashMap<>();
        for (WorkloadLedger row : ledgerRows) {
            extraByEmployee.merge(row.getEmployeeId(), row.getMinutesDelta(), Integer::sum);
        }

        Map<UUID, Map<UUID, SkillGrant>> skillsByEmp = new HashMap<>();
        for (EmployeeSkill es : allSkills) {
            skillsByEmp
                    .computeIfAbsent(es.getEmployeeId(), ignored -> new HashMap<>())
                    .put(es.getSkillId(), new SkillGrant(es.getProficiencyLevel(), es.isCertified(), es.getExpiresAt()));
        }

        Map<UUID, List<AvailabilityWindow>> availByEmp = new HashMap<>();
        for (EmployeeAvailability a : allAvail) {
            DayOfWeek dow = a.getDayOfWeek() == null ? null : DayOfWeek.of(a.getDayOfWeek());
            availByEmp
                    .computeIfAbsent(a.getEmployeeId(), ignored -> new ArrayList<>())
                    .add(new AvailabilityWindow(
                            AvailabilityType.valueOf(a.getWindowType().name()),
                            dow,
                            a.getSpecificDate(),
                            a.getStartTime(),
                            a.getEndTime()
                    ));
        }

        Map<UUID, Integer> employeeVersions = new HashMap<>();
        List<EmployeeState> employeeStates = new ArrayList<>(employees.size());
        for (Employee e : employees) {
            employeeVersions.put(e.getId(), e.getVersion());
            int lookbackExtra = Math.max(0, extraByEmployee.getOrDefault(e.getId(), 0));
            employeeStates.add(new EmployeeState(
                    e.getId(),
                    e.getFullName(),
                    Department.valueOf(e.getDepartment().name()),
                    e.isActive(),
                    e.getTargetWeeklyMinutes(),
                    e.getMaxWeeklyMinutesOverride(),
                    skillsByEmp.getOrDefault(e.getId(), Map.of()),
                    availByEmp.getOrDefault(e.getId(), List.of()),
                    lookbackExtra
            ));
        }

        Map<UUID, List<ShiftDutyState>> dutiesByShift = new HashMap<>();
        for (ShiftResponsibility sr : allDuties) {
            Responsibility r = respById.get(sr.getResponsibilityId());
            if (r == null) {
                continue;
            }
            dutiesByShift
                    .computeIfAbsent(sr.getShiftId(), ignored -> new ArrayList<>())
                    .add(new ShiftDutyState(
                            sr.getId(),
                            r.getId(),
                            r.getName(),
                            Criticality.valueOf(r.getCriticality().name()),
                            r.getRequiredSkillId(),
                            r.getMinProficiency(),
                            r.isRequiresCertification(),
                            r.isCanShareOnDuty(),
                            sr.getAssignedEmployeeId()
                    ));
        }

        Map<UUID, Integer> shiftVersions = new HashMap<>();
        Map<UUID, Shift> shiftsById = new HashMap<>();
        List<ShiftState> shiftStates = new ArrayList<>(shifts.size());
        for (Shift s : shifts) {
            shiftVersions.put(s.getId(), s.getVersion());
            shiftsById.put(s.getId(), s);
            shiftStates.add(new ShiftState(
                    s.getId(),
                    Department.valueOf(s.getDepartment().name()),
                    s.getShiftDate(),
                    s.getStartAt(),
                    s.getEndAt(),
                    s.isPeakShift(),
                    s.getAssignedEmployeeId(),
                    dutiesByShift.getOrDefault(s.getId(), List.of())
            ));
        }

        PlanningSnapshot snapshot = new PlanningSnapshot(
                policy,
                absentShiftEntity.getId(),
                absence.getEmployeeId(),
                employeeStates,
                shiftStates
        );

        String hash = SnapshotHasher.sha256(
                snapshot, employeeVersions, shiftVersions, allAvail, shifts, allDuties, ledgerRows
        );

        return new MappedSnapshot(snapshot, hash, settings, employeeVersions, shiftVersions, shiftsById);
    }
}
