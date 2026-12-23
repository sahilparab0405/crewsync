package com.crewsync.workforce;

import com.crewsync.absence.Absence;
import com.crewsync.absence.AbsenceDtos;
import com.crewsync.absence.AbsenceRepository;
import com.crewsync.absence.AbsenceService;
import com.crewsync.absence.AbsenceStatus;
import com.crewsync.scheduling.CoverageStatus;
import com.crewsync.scheduling.SchedulingDtos;
import com.crewsync.scheduling.SchedulingService;
import com.crewsync.scheduling.Shift;
import com.crewsync.scheduling.ShiftRepository;
import com.crewsync.scheduling.ShiftResponsibility;
import com.crewsync.scheduling.ShiftResponsibilityRepository;
import com.crewsync.scheduling.ShiftStatus;
import com.crewsync.settings.RestaurantSettings;
import com.crewsync.settings.RestaurantSettingsRepository;
import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkforceAndSchedulingServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-20T08:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private static final UUID ACTOR = UUID.randomUUID();

    private EmployeeRepository employeeRepository;
    private EmployeeSkillRepository employeeSkillRepository;
    private EmployeeAvailabilityRepository availabilityRepository;
    private SkillRepository skillRepository;
    private ResponsibilityRepository responsibilityRepository;
    private ShiftRepository shiftRepository;
    private ShiftResponsibilityRepository shiftResponsibilityRepository;
    private AbsenceRepository absenceRepository;
    private RestaurantSettingsRepository settingsRepository;
    private AuditService auditService;

    private EmployeeService employeeService;
    private SchedulingService schedulingService;
    private AbsenceService absenceService;

    @BeforeEach
    void setUp() {
        employeeRepository = mock(EmployeeRepository.class);
        employeeSkillRepository = mock(EmployeeSkillRepository.class);
        availabilityRepository = mock(EmployeeAvailabilityRepository.class);
        skillRepository = mock(SkillRepository.class);
        responsibilityRepository = mock(ResponsibilityRepository.class);
        shiftRepository = mock(ShiftRepository.class);
        shiftResponsibilityRepository = mock(ShiftResponsibilityRepository.class);
        absenceRepository = mock(AbsenceRepository.class);
        settingsRepository = mock(RestaurantSettingsRepository.class);
        auditService = mock(AuditService.class);

        RestaurantSettings demoSettings = new RestaurantSettings(
                RestaurantSettings.SINGLETON_ID, "Harbour Hearth Bistro", "Asia/Kolkata",
                600, 540, 2880, 2400, 14, (short) 2, 120, FIXED_NOW
        );
        when(settingsRepository.findById(RestaurantSettings.SINGLETON_ID)).thenReturn(Optional.of(demoSettings));
        when(settingsRepository.findSingletonForUpdate()).thenReturn(Optional.of(demoSettings));

        employeeService = new EmployeeService(employeeRepository, employeeSkillRepository,
                availabilityRepository, skillRepository, settingsRepository, auditService, FIXED_CLOCK);
        schedulingService = new SchedulingService(shiftRepository, shiftResponsibilityRepository,
                employeeRepository, responsibilityRepository, settingsRepository, auditService, FIXED_CLOCK);
        absenceService = new AbsenceService(absenceRepository, shiftRepository,
                shiftResponsibilityRepository, employeeRepository, settingsRepository, auditService, FIXED_CLOCK);
    }

    @Test
    void employeeUpdateRejectsStaleExpectedVersionWith409() {
        UUID empId = UUID.randomUUID();
        Employee emp = new Employee(empId, "EMP-1", "Rohan", Department.BAR, 2400, null, true, FIXED_NOW);
        when(employeeRepository.findById(empId)).thenReturn(Optional.of(emp));

        assertThatThrownBy(() -> employeeService.update(empId,
                new WorkforceDtos.UpdateEmployeeRequest("Rohan K.", Department.BAR, 2400, null, true, 3), ACTOR))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("OPTIMISTIC_LOCK_CONFLICT");
                });
    }

    @Test
    void availabilityRejectsInvalidOrderAndMismatchedTargetType() {
        UUID empId = UUID.randomUUID();
        when(employeeRepository.existsById(empId)).thenReturn(true);

        // endTime <= startTime
        assertThatThrownBy(() -> employeeService.addAvailability(empId,
                new WorkforceDtos.CreateAvailabilityRequest(
                        AvailabilityType.RECURRING_AVAILABLE, (short) 5, null,
                        LocalTime.of(22, 0), LocalTime.of(17, 0), null), ACTOR))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("INVALID_TIME_WINDOW");

        // RECURRING_* with specificDate instead of dayOfWeek
        assertThatThrownBy(() -> employeeService.addAvailability(empId,
                new WorkforceDtos.CreateAvailabilityRequest(
                        AvailabilityType.RECURRING_AVAILABLE, null, LocalDate.of(2026, 12, 25),
                        LocalTime.of(17, 0), LocalTime.of(23, 0), null), ACTOR))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("INVALID_AVAILABILITY_WINDOW");

        // DATE_* with dayOfWeek
        assertThatThrownBy(() -> employeeService.addAvailability(empId,
                new WorkforceDtos.CreateAvailabilityRequest(
                        AvailabilityType.DATE_UNAVAILABLE, (short) 5, LocalDate.of(2026, 12, 25),
                        LocalTime.of(17, 0), LocalTime.of(23, 0), null), ACTOR))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("INVALID_AVAILABILITY_WINDOW");
    }

    @Test
    void createShiftComputesAsiaKolkataLocalDateAndRejectsOverlapWith422() {
        UUID empId = UUID.randomUUID();
        Employee emp = new Employee(empId, "EMP-B01", "Arjun", Department.BAR, 2400, null, true, FIXED_NOW);
        when(employeeRepository.findById(empId)).thenReturn(Optional.of(emp));
        when(employeeRepository.findAllById(any())).thenReturn(List.of(emp));

        // 2026-12-26T19:00Z is 2026-12-27 00:30 IST (next local day in Asia/Kolkata!)
        Instant startUtc = Instant.parse("2026-12-26T19:00:00Z");
        Instant endUtc = Instant.parse("2026-12-26T23:00:00Z");
        when(shiftRepository.findOverlappingActiveShifts(empId, startUtc, endUtc, null)).thenReturn(List.of());
        when(shiftRepository.saveAndFlush(any(Shift.class))).thenAnswer(inv -> inv.getArgument(0));
        when(shiftResponsibilityRepository.findByShiftIdIn(any())).thenReturn(List.of());

        SchedulingDtos.ShiftResponse created = schedulingService.create(
                new SchedulingDtos.CreateShiftRequest(Department.BAR, startUtc, endUtc, empId, false, List.of()),
                ACTOR
        );
        assertThat(created.shiftDate()).isEqualTo(LocalDate.of(2026, 12, 27));

        // Now simulate overlapping shift -> 422 SHIFT_OVERLAP
        Shift existing = new Shift(UUID.randomUUID(), Department.BAR, LocalDate.of(2026, 12, 27),
                startUtc, endUtc, empId, ShiftStatus.SCHEDULED, false, FIXED_NOW);
        when(shiftRepository.findOverlappingActiveShifts(empId, startUtc, endUtc, null)).thenReturn(List.of(existing));

        assertThatThrownBy(() -> schedulingService.create(
                new SchedulingDtos.CreateShiftRequest(Department.BAR, startUtc, endUtc, empId, false, List.of()),
                ACTOR))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(api.getCode()).isEqualTo("SHIFT_OVERLAP");
                });

        // Shift > 16h -> 422 INVALID_TIME_WINDOW
        assertThatThrownBy(() -> schedulingService.create(
                new SchedulingDtos.CreateShiftRequest(Department.BAR, startUtc, startUtc.plusSeconds(17 * 3600L), null, false, List.of()),
                ACTOR))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("INVALID_TIME_WINDOW");
    }

    @Test
    void createShiftTranslatesDbExclusionConstraintTo422ShiftOverlap() {
        UUID empId = UUID.randomUUID();
        Employee emp = new Employee(empId, "EMP-1", "Arjun", Department.BAR, 2400, null, true, FIXED_NOW);
        when(employeeRepository.findById(empId)).thenReturn(Optional.of(emp));
        Instant startUtc = Instant.parse("2026-12-26T13:30:00Z");
        Instant endUtc = Instant.parse("2026-12-26T19:30:00Z");
        when(shiftRepository.findOverlappingActiveShifts(empId, startUtc, endUtc, null)).thenReturn(List.of());
        when(shiftRepository.saveAndFlush(any(Shift.class))).thenThrow(new DataIntegrityViolationException("excl_shift_no_overlap"));

        assertThatThrownBy(() -> schedulingService.create(
                new SchedulingDtos.CreateShiftRequest(Department.BAR, startUtc, endUtc, empId, false, List.of()),
                ACTOR))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(api.getCode()).isEqualTo("SHIFT_OVERLAP");
                });
    }

    @Test
    void reportPreShiftAbsenceMarksShiftDisruptedAndDutiesUncovered() {
        UUID shiftId = UUID.randomUUID();
        UUID empId = UUID.randomUUID();
        Shift shift = new Shift(shiftId, Department.KITCHEN, LocalDate.of(2026, 12, 25),
                Instant.parse("2026-12-25T11:30:00Z"), Instant.parse("2026-12-25T17:30:00Z"),
                empId, ShiftStatus.SCHEDULED, true, FIXED_NOW);
        ShiftResponsibility duty = new ShiftResponsibility(UUID.randomUUID(), shiftId, UUID.randomUUID(), empId, CoverageStatus.COVERED);
        Employee emp = new Employee(empId, "EMP-K01", "Vikram Sharma", Department.KITCHEN, 2400, null, true, FIXED_NOW);

        when(shiftRepository.findById(shiftId)).thenReturn(Optional.of(shift));
        when(absenceRepository.existsActiveForShift(any(), any())).thenReturn(false);
        when(absenceRepository.saveAndFlush(any(Absence.class))).thenAnswer(inv -> inv.getArgument(0));
        when(shiftRepository.saveAndFlush(any(Shift.class))).thenAnswer(inv -> inv.getArgument(0));
        when(shiftResponsibilityRepository.findByShiftId(shiftId)).thenReturn(List.of(duty));
        when(shiftRepository.findAllById(any())).thenReturn(List.of(shift));
        when(employeeRepository.findAllById(any())).thenReturn(List.of(emp));

        AbsenceDtos.AbsenceResponse response = absenceService.reportPreShiftAbsence(
                new AbsenceDtos.ReportAbsenceRequest(shiftId, empId, "Fever before shift"), ACTOR);

        assertThat(response.status()).isEqualTo(AbsenceStatus.OPEN);
        assertThat(shift.getStatus()).isEqualTo(ShiftStatus.DISRUPTED);
        assertThat(duty.getCoverageStatus()).isEqualTo(CoverageStatus.UNCOVERED);
        verify(settingsRepository).findSingletonForUpdate();
        verify(auditService).record(any(), any(), any(), any(), any(), any());
    }

    @Test
    void allSnapshotInvalidatingWritersAcquireSingletonFenceBeforeReadsOrWrites() {
        UUID empId = UUID.randomUUID();
        UUID skillId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        UUID winId = UUID.randomUUID();

        Employee existingEmp = new Employee(empId, "EMP-1", "Maya Rao", Department.KITCHEN, 2400, null, true, FIXED_NOW);
        Skill existingSkill = new Skill(skillId, "GRILL", "Grill Station", false);
        Shift existingShift = new Shift(shiftId, Department.FOH, LocalDate.of(2026, 12, 22),
                FIXED_NOW, FIXED_NOW.plusSeconds(18000), null, ShiftStatus.SCHEDULED, false, FIXED_NOW);

        when(employeeRepository.existsByEmployeeCodeIgnoreCase(any())).thenReturn(false);
        when(employeeRepository.findById(empId)).thenReturn(Optional.of(existingEmp));
        when(employeeRepository.existsById(empId)).thenReturn(true);
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenAnswer(i -> i.getArgument(0));
        when(employeeSkillRepository.findByIdEmployeeId(empId)).thenReturn(List.of());
        when(employeeSkillRepository.findByIdEmployeeIdIn(any())).thenReturn(List.of());
        when(skillRepository.findAllById(any())).thenReturn(List.of(existingSkill));
        when(skillRepository.findAll()).thenReturn(List.of(existingSkill));
        when(availabilityRepository.saveAndFlush(any(EmployeeAvailability.class))).thenAnswer(i -> i.getArgument(0));
        when(availabilityRepository.findByIdAndEmployeeId(winId, empId)).thenReturn(Optional.of(
                new EmployeeAvailability(winId, empId, AvailabilityType.RECURRING_AVAILABLE,
                        (short) 1, null, LocalTime.of(9, 0), LocalTime.of(17, 0), null)));
        when(shiftRepository.findById(shiftId)).thenReturn(Optional.of(existingShift));
        when(shiftRepository.saveAndFlush(any(Shift.class))).thenAnswer(i -> i.getArgument(0));
        when(shiftResponsibilityRepository.findByShiftId(shiftId)).thenReturn(List.of());
        when(shiftResponsibilityRepository.findByShiftIdIn(any())).thenReturn(List.of());

        // EmployeeService: create, update, upsertSkills, addAvailability, deleteAvailability
        employeeService.create(new WorkforceDtos.CreateEmployeeRequest("EMP-99", "Fence Test", Department.FOH, 1800, null, true), ACTOR);
        employeeService.update(empId, new WorkforceDtos.UpdateEmployeeRequest("Maya R.", Department.KITCHEN, 2400, null, true, 0), ACTOR);
        employeeService.upsertSkills(empId, new WorkforceDtos.UpsertEmployeeSkillsRequest(
                List.of(new WorkforceDtos.EmployeeSkillGrantRequest(skillId, (short) 2, false, null))), ACTOR);
        employeeService.addAvailability(empId, new WorkforceDtos.CreateAvailabilityRequest(
                AvailabilityType.RECURRING_AVAILABLE, (short) 2, null, LocalTime.of(9, 0), LocalTime.of(17, 0), null), ACTOR);
        employeeService.deleteAvailability(empId, winId, ACTOR);

        // SchedulingService: create, update, cancel
        Instant shiftStart = Instant.parse("2026-12-23T05:30:00Z");
        Instant shiftEnd = Instant.parse("2026-12-23T10:30:00Z");
        schedulingService.create(new SchedulingDtos.CreateShiftRequest(Department.FOH, shiftStart, shiftEnd, null, false, List.of()), ACTOR);
        schedulingService.update(shiftId, new SchedulingDtos.UpdateShiftRequest(Department.FOH, shiftStart, shiftEnd, null, false, List.of(), 0), ACTOR);
        schedulingService.cancel(shiftId, ACTOR);

        // Every one of the 8 methods acquired the singleton fence exactly once
        verify(settingsRepository, org.mockito.Mockito.times(8)).findSingletonForUpdate();

        // Confirm fence precedes repository reads/writes on update & upsertSkills & scheduling update
        var empOrder = org.mockito.Mockito.inOrder(settingsRepository, employeeRepository, employeeSkillRepository, availabilityRepository);
        empOrder.verify(settingsRepository).findSingletonForUpdate();
        empOrder.verify(employeeRepository).saveAndFlush(any(Employee.class));
        empOrder.verify(settingsRepository).findSingletonForUpdate();
        empOrder.verify(employeeRepository).findById(empId);
        empOrder.verify(settingsRepository).findSingletonForUpdate();
        empOrder.verify(employeeSkillRepository).saveAllAndFlush(any());
        empOrder.verify(settingsRepository).findSingletonForUpdate();
        empOrder.verify(availabilityRepository).saveAndFlush(any(EmployeeAvailability.class));
        empOrder.verify(settingsRepository).findSingletonForUpdate();
        empOrder.verify(availabilityRepository).delete(any(EmployeeAvailability.class));

        // Missing singleton row fails safely with 404 NOT_FOUND across services
        when(settingsRepository.findSingletonForUpdate()).thenReturn(Optional.empty());
        assertThatThrownBy(() -> employeeService.update(empId,
                new WorkforceDtos.UpdateEmployeeRequest("Maya", Department.KITCHEN, 2400, null, true, 0), ACTOR))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> schedulingService.create(
                new SchedulingDtos.CreateShiftRequest(Department.FOH, shiftStart, shiftEnd, null, false, List.of()), ACTOR))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> schedulingService.cancel(shiftId, ACTOR))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void reportAbsenceRejectsDuplicateActiveAndMismatchedEmployeeAndNonScheduledShift() {
        UUID shiftId = UUID.randomUUID();
        UUID empId = UUID.randomUUID();
        UUID wrongEmpId = UUID.randomUUID();
        Shift scheduled = new Shift(shiftId, Department.KITCHEN, LocalDate.of(2026, 12, 25),
                Instant.parse("2026-12-25T11:30:00Z"), Instant.parse("2026-12-25T17:30:00Z"),
                empId, ShiftStatus.SCHEDULED, true, FIXED_NOW);
        when(shiftRepository.findById(shiftId)).thenReturn(Optional.of(scheduled));

        // Wrong employee
        assertThatThrownBy(() -> absenceService.reportPreShiftAbsence(
                new AbsenceDtos.ReportAbsenceRequest(shiftId, wrongEmpId, "Wrong"), ACTOR))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("EMPLOYEE_NOT_ASSIGNED_TO_SHIFT");

        // Duplicate active absence
        when(absenceRepository.existsActiveForShift(any(), any())).thenReturn(true);
        assertThatThrownBy(() -> absenceService.reportPreShiftAbsence(
                new AbsenceDtos.ReportAbsenceRequest(shiftId, empId, "Dup"), ACTOR))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("DUPLICATE_ACTIVE_ABSENCE");
                });

        // Already DISRUPTED shift
        scheduled.markDisrupted(FIXED_NOW);
        assertThatThrownBy(() -> absenceService.reportPreShiftAbsence(
                new AbsenceDtos.ReportAbsenceRequest(shiftId, empId, "Again"), ACTOR))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("INVALID_SHIFT_STATE");
    }
}
