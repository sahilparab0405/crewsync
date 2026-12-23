package com.crewsync.recovery;

import com.crewsync.absence.Absence;
import com.crewsync.absence.AbsenceStatus;
import com.crewsync.engine.model.PolicyConfig;
import com.crewsync.scheduling.Shift;
import com.crewsync.scheduling.ShiftRepository;
import com.crewsync.scheduling.ShiftResponsibility;
import com.crewsync.scheduling.ShiftResponsibilityRepository;
import com.crewsync.scheduling.ShiftStatus;
import com.crewsync.seed.HarbourHearthDemoSeeder;
import com.crewsync.seed.WorkloadLedger;
import com.crewsync.seed.WorkloadLedgerRepository;
import com.crewsync.settings.RestaurantSettings;
import com.crewsync.settings.RestaurantSettingsRepository;
import com.crewsync.workforce.AvailabilityType;
import com.crewsync.workforce.Criticality;
import com.crewsync.workforce.Department;
import com.crewsync.workforce.Employee;
import com.crewsync.workforce.EmployeeAvailability;
import com.crewsync.workforce.EmployeeAvailabilityRepository;
import com.crewsync.workforce.EmployeeRepository;
import com.crewsync.workforce.EmployeeSkill;
import com.crewsync.workforce.EmployeeSkillRepository;
import com.crewsync.workforce.Responsibility;
import com.crewsync.workforce.ResponsibilityRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.crewsync.seed.HarbourHearthDemoSeeder.FRI;
import static com.crewsync.seed.HarbourHearthDemoSeeder.SAT;
import static com.crewsync.seed.HarbourHearthDemoSeeder.SUN;
import static com.crewsync.seed.HarbourHearthDemoSeeder.ist;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SnapshotMapperAndHasherTest {

    private static final Instant NOW = Instant.parse("2026-12-20T08:00:00Z");

    @Test
    void mapsOvernightShiftAndStrictlyPriorWorkloadLedgerWithoutDoubleCounting() {
        UUID empId = UUID.randomUUID();
        UUID shiftId = UUID.randomUUID();
        UUID respId = UUID.randomUUID();
        UUID skillId = UUID.randomUUID();

        RestaurantSettingsRepository settingsRepo = mock(RestaurantSettingsRepository.class);
        EmployeeRepository empRepo = mock(EmployeeRepository.class);
        EmployeeSkillRepository empSkillRepo = mock(EmployeeSkillRepository.class);
        EmployeeAvailabilityRepository availRepo = mock(EmployeeAvailabilityRepository.class);
        ShiftRepository shiftRepo = mock(ShiftRepository.class);
        ShiftResponsibilityRepository srRepo = mock(ShiftResponsibilityRepository.class);
        ResponsibilityRepository respRepo = mock(ResponsibilityRepository.class);
        WorkloadLedgerRepository ledgerRepo = mock(WorkloadLedgerRepository.class);

        when(settingsRepo.findById(RestaurantSettings.SINGLETON_ID)).thenReturn(Optional.of(
                new RestaurantSettings(RestaurantSettings.SINGLETON_ID, "Harbour Hearth Bistro", "Asia/Kolkata",
                        600, 540, 2880, 2400, 14, (short) 2, 120, NOW)
        ));
        Employee maya = new Employee(empId, "EMP-K02", "Maya Rao", Department.KITCHEN, 2400, null, true, NOW);
        when(empRepo.findAllByOrderByEmployeeCodeAsc()).thenReturn(List.of(maya));
        when(empSkillRepo.findByIdEmployeeIdIn(any())).thenReturn(List.of(
                new EmployeeSkill(empId, skillId, (short) 2, false, null)
        ));
        when(availRepo.findByEmployeeIdIn(any())).thenReturn(List.of(
                new EmployeeAvailability(UUID.randomUUID(), empId, AvailabilityType.RECURRING_AVAILABLE,
                        (short) 6, null, LocalTime.of(0, 0), LocalTime.MAX, "opt-in")
        ));

        // Overnight Sat 19:00 IST -> Sun 01:00 IST
        Shift overnight = new Shift(shiftId, Department.BAR, SAT, ist(SAT, 19, 0), ist(SUN, 1, 0),
                empId, ShiftStatus.DISRUPTED, true, NOW);
        when(shiftRepo.findById(shiftId)).thenReturn(Optional.of(overnight));
        when(shiftRepo.findActiveInDateWindow(any(), any())).thenReturn(List.of(overnight));
        when(srRepo.findByShiftIdIn(any())).thenReturn(List.of(
                new ShiftResponsibility(UUID.randomUUID(), shiftId, respId, empId, com.crewsync.scheduling.CoverageStatus.UNCOVERED)
        ));
        when(respRepo.findAll()).thenReturn(List.of(
                new Responsibility(respId, "BAR_LEAD", "Bar Lead", Department.BAR, Criticality.CRITICAL, skillId, (short) 1, false, false)
        ));
        // Lookback window for SAT 2026-12-26 is [2026-12-12, 2026-12-25] (strictly prior to SAT)
        when(ledgerRepo.findByEventDateBetween(SAT.minusDays(14), SAT.minusDays(1))).thenReturn(List.of(
                new WorkloadLedger(UUID.randomUUID(), empId, LocalDate.of(2026, 12, 13), null, "EXTRA_SHIFT", 480, null, NOW)
        ));

        Absence absence = new Absence(UUID.randomUUID(), shiftId, empId, "Sick", AbsenceStatus.OPEN, UUID.randomUUID(), NOW);
        SnapshotMapper mapper = new SnapshotMapper(settingsRepo, empRepo, empSkillRepo, availRepo,
                shiftRepo, srRepo, respRepo, ledgerRepo);

        SnapshotMapper.MappedSnapshot mapped = mapper.buildForAbsence(absence);
        assertThat(mapped.snapshot().policy().timezone()).isEqualTo(HarbourHearthDemoSeeder.IST);
        assertThat(mapped.snapshot().absentShift().shiftDate()).isEqualTo(SAT);
        assertThat(mapped.snapshot().absentShift().durationMinutes()).isEqualTo(360);
        assertThat(mapped.snapshot().employees().get(0).extraMinutesLookback()).isEqualTo(480);
        assertThat(mapped.snapshotHash()).hasSize(64).matches("^[0-9a-f]{64}$");
    }

    @Test
    void snapshotHashIsOrderIndependentAndSensitiveToRelevantChanges() {
        UUID e1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID e2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID s1 = UUID.fromString("00000000-0000-0000-0000-000000000010");
        UUID s2 = UUID.fromString("00000000-0000-0000-0000-000000000020");

        PolicyConfig policy = PolicyConfig.demoDefaults();
        var emps = List.of(
                new com.crewsync.engine.model.EmployeeState(e1, "A", com.crewsync.engine.model.Department.KITCHEN, true, 2400, null, Map.of(), List.of(), 0),
                new com.crewsync.engine.model.EmployeeState(e2, "B", com.crewsync.engine.model.Department.BAR, true, 1800, null, Map.of(), List.of(), 120)
        );
        var shifts = List.of(
                new com.crewsync.engine.model.ShiftState(s1, com.crewsync.engine.model.Department.KITCHEN, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), true, e1, List.of()),
                new com.crewsync.engine.model.ShiftState(s2, com.crewsync.engine.model.Department.BAR, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), true, e2, List.of())
        );
        Shift ent1 = new Shift(s1, Department.KITCHEN, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), e1, ShiftStatus.DISRUPTED, true, NOW);
        Shift ent2 = new Shift(s2, Department.BAR, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), e2, ShiftStatus.SCHEDULED, true, NOW);
        EmployeeAvailability a1 = new EmployeeAvailability(UUID.fromString("00000000-0000-0000-0000-000000000100"), e1,
                AvailabilityType.RECURRING_AVAILABLE, (short) 5, null, LocalTime.of(0, 0), LocalTime.MAX, "note-1");
        EmployeeAvailability a2 = new EmployeeAvailability(UUID.fromString("00000000-0000-0000-0000-000000000200"), e2,
                AvailabilityType.RECURRING_AVAILABLE, (short) 5, null, LocalTime.of(0, 0), LocalTime.MAX, "note-2");

        var snapA = new com.crewsync.engine.model.PlanningSnapshot(policy, s1, e1, emps, shifts);
        WorkloadLedger l1 = new WorkloadLedger(
                UUID.fromString("00000000-0000-0000-0000-000000001000"),
                e2, LocalDate.of(2026, 12, 13), s2, "EXTRA_SHIFT", 120, null, NOW
        );
        String h1 = SnapshotHasher.sha256(snapA, Map.of(e1, 0, e2, 0), Map.of(s1, 0, s2, 0),
                List.of(a1, a2), List.of(ent1, ent2), List.of(), List.of(l1));

        // Shuffled order + volatile note & createdAt changed -> MUST produce identical hash
        var empsRev = new ArrayList<>(emps);
        Collections.reverse(empsRev);
        var shiftsRev = new ArrayList<>(shifts);
        Collections.reverse(shiftsRev);
        EmployeeAvailability a1DifferentNote = new EmployeeAvailability(a1.getId(), e1,
                AvailabilityType.RECURRING_AVAILABLE, (short) 5, null, LocalTime.of(0, 0), LocalTime.MAX, "volatile-note-changed");
        WorkloadLedger l1DifferentCreatedAt = new WorkloadLedger(
                l1.getId(), l1.getEmployeeId(), l1.getEventDate(), l1.getShiftId(),
                l1.getSourceType(), l1.getMinutesDelta(), l1.getPlanId(), NOW.plusSeconds(999)
        );
        var snapB = new com.crewsync.engine.model.PlanningSnapshot(policy, s1, e1, empsRev, shiftsRev);
        String h2 = SnapshotHasher.sha256(snapB, Map.of(e2, 0, e1, 0), Map.of(s2, 0, s1, 0),
                List.of(a2, a1DifferentNote), List.of(ent2, ent1), List.of(), List.of(l1DifferentCreatedAt));
        assertThat(h2).isEqualTo(h1);

        // Changing shift version -> MUST change hash
        String hVer = SnapshotHasher.sha256(snapA, Map.of(e1, 0, e2, 0), Map.of(s1, 1, s2, 0),
                List.of(a1, a2), List.of(ent1, ent2), List.of(), List.of(l1));
        assertThat(hVer).isNotEqualTo(h1);

        // Changing lookback extra minutes -> MUST change hash
        var empsChangedExtra = List.of(
                emps.get(0),
                new com.crewsync.engine.model.EmployeeState(e2, "B", com.crewsync.engine.model.Department.BAR, true, 1800, null, Map.of(), List.of(), 240)
        );
        var snapExtra = new com.crewsync.engine.model.PlanningSnapshot(policy, s1, e1, empsChangedExtra, shifts);
        String hExtra = SnapshotHasher.sha256(snapExtra, Map.of(e1, 0, e2, 0), Map.of(s1, 0, s2, 0),
                List.of(a1, a2), List.of(ent1, ent2), List.of(), List.of(l1));
        assertThat(hExtra).isNotEqualTo(h1);

        // Changing policy minRestMinutes -> MUST change hash
        PolicyConfig p2 = new PolicyConfig(policy.timezone(), 720, 540, 2880, 2400, 14, 2, 1000L, 10000, 8, 3);
        var snapPolicy = new com.crewsync.engine.model.PlanningSnapshot(p2, s1, e1, emps, shifts);
        String hPolicy = SnapshotHasher.sha256(snapPolicy, Map.of(e1, 0, e2, 0), Map.of(s1, 0, s2, 0),
                List.of(a1, a2), List.of(ent1, ent2), List.of(), List.of(l1));
        assertThat(hPolicy).isNotEqualTo(h1);
    }

    @Test
    void snapshotHashTracksIndividualWorkloadLedgerEntriesRegardlessOfOrderOrZeroSumOffsets() {
        UUID e1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID s1 = UUID.fromString("00000000-0000-0000-0000-000000000010");
        UUID p1 = UUID.fromString("00000000-0000-0000-0000-000000000900");
        PolicyConfig policy = PolicyConfig.demoDefaults();
        var emps = List.of(new com.crewsync.engine.model.EmployeeState(
                e1, "Maya", com.crewsync.engine.model.Department.KITCHEN, true, 2400, null, Map.of(), List.of(), 120));
        var shifts = List.of(new com.crewsync.engine.model.ShiftState(
                s1, com.crewsync.engine.model.Department.KITCHEN, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), true, e1, List.of()));
        Shift ent1 = new Shift(s1, Department.KITCHEN, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), e1, ShiftStatus.DISRUPTED, true, NOW);
        var snap = new com.crewsync.engine.model.PlanningSnapshot(policy, s1, e1, emps, shifts);

        WorkloadLedger base = new WorkloadLedger(
                UUID.fromString("00000000-0000-0000-0000-000000002001"),
                e1, LocalDate.of(2026, 12, 13), s1, "EXTRA_SHIFT", 120, null, NOW);
        WorkloadLedger plus60 = new WorkloadLedger(
                UUID.fromString("00000000-0000-0000-0000-000000002002"),
                e1, LocalDate.of(2026, 12, 14), null, "MANUAL_ADJUSTMENT", 60, null, NOW);
        WorkloadLedger minus60 = new WorkloadLedger(
                UUID.fromString("00000000-0000-0000-0000-000000002003"),
                e1, LocalDate.of(2026, 12, 15), null, "MANUAL_ADJUSTMENT", -60, null, NOW);

        String hBase = SnapshotHasher.sha256(snap, Map.of(e1, 0), Map.of(s1, 0), List.of(), List.of(ent1), List.of(), List.of(base));
        // Removed row -> MUST differ
        String hRemoved = SnapshotHasher.sha256(snap, Map.of(e1, 0), Map.of(s1, 0), List.of(), List.of(ent1), List.of(), List.of());
        assertThat(hRemoved).isNotEqualTo(hBase);

        // Offsetting +60/-60 entries keep aggregated sum == 120, yet hash MUST differ!
        String hOffsetA = SnapshotHasher.sha256(snap, Map.of(e1, 0), Map.of(s1, 0), List.of(), List.of(ent1), List.of(), List.of(base, plus60, minus60));
        String hOffsetB = SnapshotHasher.sha256(snap, Map.of(e1, 0), Map.of(s1, 0), List.of(), List.of(ent1), List.of(), List.of(minus60, base, plus60));
        assertThat(hOffsetA).isNotEqualTo(hBase);
        assertThat(hOffsetB).isEqualTo(hOffsetA); // Retrieval order independent

        // Changed eventDate / sourceType / planId -> MUST differ
        String hDate = SnapshotHasher.sha256(snap, Map.of(e1, 0), Map.of(s1, 0), List.of(), List.of(ent1), List.of(),
                List.of(new WorkloadLedger(base.getId(), e1, LocalDate.of(2026, 12, 16), s1, "EXTRA_SHIFT", 120, null, NOW)));
        String hType = SnapshotHasher.sha256(snap, Map.of(e1, 0), Map.of(s1, 0), List.of(), List.of(ent1), List.of(),
                List.of(new WorkloadLedger(base.getId(), e1, LocalDate.of(2026, 12, 13), s1, "COMMITTED_RECOVERY", 120, null, NOW)));
        String hPlan = SnapshotHasher.sha256(snap, Map.of(e1, 0), Map.of(s1, 0), List.of(), List.of(ent1), List.of(),
                List.of(new WorkloadLedger(base.getId(), e1, LocalDate.of(2026, 12, 13), s1, "EXTRA_SHIFT", 120, p1, NOW)));
        assertThat(hDate).isNotEqualTo(hBase);
        assertThat(hType).isNotEqualTo(hBase);
        assertThat(hPlan).isNotEqualTo(hBase);
    }
}
