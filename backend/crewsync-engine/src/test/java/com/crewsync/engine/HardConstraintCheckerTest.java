package com.crewsync.engine;

import com.crewsync.engine.api.ChangeType;
import com.crewsync.engine.api.PlanAction;
import com.crewsync.engine.constraint.ConstraintViolation;
import com.crewsync.engine.constraint.HardConstraintChecker;
import com.crewsync.engine.constraint.ViolationCode;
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
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class HardConstraintCheckerTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate FRI = LocalDate.of(2026, 12, 25);
    private static final PolicyConfig POLICY = PolicyConfig.demoDefaults();
    private static final UUID SKILL_GRILL = UUID.randomUUID();
    private static final UUID SKILL_BAR_CERT = UUID.randomUUID();

    private final HardConstraintChecker checker = new HardConstraintChecker();

    private Instant ist(LocalDate date, int hour, int min) {
        return date.atTime(hour, min).atZone(IST).toInstant();
    }

    private ShiftDutyState grillDuty() {
        return new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Grill Lead", Criticality.CRITICAL, SKILL_GRILL, 2, false, true, null);
    }

    private ShiftState friDinner(UUID assignedId, List<ShiftDutyState> duties) {
        return new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0), true, assignedId, duties);
    }

    private AvailabilityWindow avail(DayOfWeek dow, int startH, int endH) {
        return new AvailabilityWindow(AvailabilityType.RECURRING_AVAILABLE, dow, null, LocalTime.of(startH, 0), LocalTime.of(endH, 0));
    }

    private EmployeeState emp(String name, boolean active, Map<UUID, SkillGrant> skills, List<AvailabilityWindow> windows) {
        return new EmployeeState(UUID.randomUUID(), name, Department.KITCHEN, active, 2400, null, skills, windows, 0);
    }

    @Test
    void h1FlagsInactiveAndAbsentEmployees() {
        ShiftState shift = friDinner(null, List.of());
        EmployeeState inactive = emp("Inactive", false, Map.of(), List.of(avail(DayOfWeek.FRIDAY, 9, 23)));
        assertThat(checker.checkShiftAssignment(inactive, shift, List.of(shift), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code)
                .containsExactly(ViolationCode.EMPLOYEE_INACTIVE);

        EmployeeState absent = emp("Absent", true, Map.of(), List.of(avail(DayOfWeek.FRIDAY, 9, 23)));
        assertThat(checker.checkShiftAssignment(absent, shift, List.of(shift), absent.id(), POLICY, null))
                .extracting(ConstraintViolation::code)
                .containsExactly(ViolationCode.EMPLOYEE_ABSENT);
    }

    @Test
    void h2EnforcesStrictOptInPrecedenceAndOvernightSegments() {
        ShiftState shift = friDinner(null, List.of());

        // No recorded availability -> rejected (strict opt-in!)
        EmployeeState noWindow = emp("NoOptIn", true, Map.of(), List.of());
        assertThat(checker.checkShiftAssignment(noWindow, shift, List.of(shift), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.EMPLOYEE_UNAVAILABLE);

        // Two adjacent recurring windows merge cleanly to cover shift
        AvailabilityWindow part1 = new AvailabilityWindow(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, null, LocalTime.of(16, 0), LocalTime.of(20, 0));
        AvailabilityWindow part2 = new AvailabilityWindow(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, null, LocalTime.of(19, 0), LocalTime.of(23, 30));
        EmployeeState merged = emp("Merged", true, Map.of(), List.of(part1, part2));
        assertThat(checker.checkShiftAssignment(merged, shift, List.of(shift), UUID.randomUUID(), POLICY, null)).isEmpty();

        // Disjoint gap -> rejected
        AvailabilityWindow gap1 = new AvailabilityWindow(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, null, LocalTime.of(16, 0), LocalTime.of(19, 0));
        AvailabilityWindow gap2 = new AvailabilityWindow(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, null, LocalTime.of(20, 0), LocalTime.of(23, 30));
        EmployeeState gapped = emp("Gapped", true, Map.of(), List.of(gap1, gap2));
        assertThat(checker.checkShiftAssignment(gapped, shift, List.of(shift), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.EMPLOYEE_UNAVAILABLE);

        // RECURRING_UNAVAILABLE overrides RECURRING_AVAILABLE
        AvailabilityWindow recUnavail = new AvailabilityWindow(AvailabilityType.RECURRING_UNAVAILABLE, DayOfWeek.FRIDAY, null, LocalTime.of(18, 0), LocalTime.of(19, 0));
        EmployeeState blocked = emp("Blocked", true, Map.of(), List.of(avail(DayOfWeek.FRIDAY, 9, 23), recUnavail));
        assertThat(checker.checkShiftAssignment(blocked, shift, List.of(shift), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.EMPLOYEE_UNAVAILABLE);

        // DATE_AVAILABLE overrides RECURRING_UNAVAILABLE
        AvailabilityWindow dateAvail = new AvailabilityWindow(AvailabilityType.DATE_AVAILABLE, null, FRI, LocalTime.of(17, 0), LocalTime.of(23, 0));
        EmployeeState overrideAvail = emp("DateAvail", true, Map.of(), List.of(recUnavail, dateAvail));
        assertThat(checker.checkShiftAssignment(overrideAvail, shift, List.of(shift), UUID.randomUUID(), POLICY, null)).isEmpty();

        // DATE_UNAVAILABLE overrides DATE_AVAILABLE
        AvailabilityWindow dateUnavail = new AvailabilityWindow(AvailabilityType.DATE_UNAVAILABLE, null, FRI, LocalTime.of(17, 0), LocalTime.of(18, 0));
        EmployeeState overrideUnavail = emp("DateUnavail", true, Map.of(), List.of(dateAvail, dateUnavail));
        assertThat(checker.checkShiftAssignment(overrideUnavail, shift, List.of(shift), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.EMPLOYEE_UNAVAILABLE);

        // Overnight shift (22:00 Fri -> 02:00 Sat) splits across midnight and requires both days opted-in
        ShiftState overnight = new ShiftState(UUID.randomUUID(), Department.BAR, FRI, ist(FRI, 22, 0), ist(FRI.plusDays(1), 2, 0), true, null, List.of());
        AvailabilityWindow friLate = new AvailabilityWindow(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, null, LocalTime.of(21, 0), LocalTime.MAX);
        AvailabilityWindow satEarly = new AvailabilityWindow(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.SATURDAY, null, LocalTime.of(0, 0), LocalTime.of(3, 0));
        assertThat(checker.checkShiftAssignment(emp("FriOnly", true, Map.of(), List.of(friLate)), overnight, List.of(overnight), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.EMPLOYEE_UNAVAILABLE);
        assertThat(checker.checkShiftAssignment(emp("BothDays", true, Map.of(), List.of(friLate, satEarly)), overnight, List.of(overnight), UUID.randomUUID(), POLICY, null))
                .isEmpty();

        // Partial DATE_AVAILABLE leaves remaining segment verified against RECURRING_AVAILABLE
        AvailabilityWindow earlyDate = new AvailabilityWindow(AvailabilityType.DATE_AVAILABLE, null, FRI, LocalTime.of(16, 0), LocalTime.of(19, 0));
        AvailabilityWindow lateDate = new AvailabilityWindow(AvailabilityType.DATE_AVAILABLE, null, FRI, LocalTime.of(23, 0), LocalTime.MAX);
        AvailabilityWindow prevDate = new AvailabilityWindow(AvailabilityType.DATE_AVAILABLE, null, FRI, LocalTime.of(10, 0), LocalTime.of(12, 0));
        EmployeeState partial = emp("Partial", true, Map.of(), List.of(prevDate, earlyDate, lateDate, avail(DayOfWeek.FRIDAY, 18, 23)));
        assertThat(checker.checkShiftAssignment(partial, shift, List.of(shift), UUID.randomUUID(), POLICY, null)).isEmpty();
    }

    @Test
    void h3RejectsOverlappingShiftUnlessExcluded() {
        EmployeeState e = emp("Rohan", true, Map.of(), List.of(avail(DayOfWeek.FRIDAY, 9, 23)));
        ShiftState existing = new ShiftState(UUID.randomUUID(), Department.BAR, FRI, ist(FRI, 18, 0), ist(FRI, 22, 0), false, e.id(), List.of());
        ShiftState target = friDinner(null, List.of());

        assertThat(checker.checkShiftAssignment(e, target, List.of(existing, target), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).contains(ViolationCode.TIME_OVERLAP);
        assertThat(checker.checkShiftAssignment(e, target, List.of(existing, target), UUID.randomUUID(), POLICY, existing.id()))
                .isEmpty();
    }

    @Test
    void h4ChecksSkillProficiencyAndCertificateValidity() {
        ShiftDutyState grill = grillDuty();
        ShiftDutyState certDuty = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Bar Lead", Criticality.CRITICAL, SKILL_BAR_CERT, 1, true, false, null);
        ShiftState shift = friDinner(null, List.of(grill, certDuty));
        List<AvailabilityWindow> windows = List.of(avail(DayOfWeek.FRIDAY, 9, 23));

        // Missing skill + missing cert skill
        assertThat(checker.checkShiftAssignment(emp("None", true, Map.of(), windows), shift, List.of(shift), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.SKILL_MISSING, ViolationCode.SKILL_MISSING);

        // Low proficiency + uncertified
        EmployeeState weak = emp("Weak", true, Map.of(
                SKILL_GRILL, new SkillGrant(1, false, null),
                SKILL_BAR_CERT, new SkillGrant(2, false, null)
        ), windows);
        assertThat(checker.checkShiftAssignment(weak, shift, List.of(shift), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.PROFICIENCY_LOW, ViolationCode.CERT_MISSING);

        // Expired cert
        EmployeeState expired = emp("Exp", true, Map.of(
                SKILL_GRILL, new SkillGrant(2, false, null),
                SKILL_BAR_CERT, new SkillGrant(2, true, FRI.minusDays(1))
        ), windows);
        assertThat(checker.checkShiftAssignment(expired, shift, List.of(shift), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.CERT_EXPIRED);

        // Valid on exact expiry date & null expiry
        EmployeeState exactExpiry = emp("Exact", true, Map.of(
                SKILL_GRILL, new SkillGrant(2, false, null),
                SKILL_BAR_CERT, new SkillGrant(2, true, FRI)
        ), windows);
        assertThat(checker.checkShiftAssignment(exactExpiry, shift, List.of(shift), UUID.randomUUID(), POLICY, null)).isEmpty();
        EmployeeState noExpiry = emp("NoExp", true, Map.of(
                SKILL_GRILL, new SkillGrant(2, false, null),
                SKILL_BAR_CERT, new SkillGrant(2, true, null)
        ), windows);
        assertThat(checker.checkShiftAssignment(noExpiry, shift, List.of(shift), UUID.randomUUID(), POLICY, null)).isEmpty();
    }

    @Test
    void h5EnforcesMinimumRestBoundaryAcrossMidnight() {
        EmployeeState e = emp("Ria", true, Map.of(), List.of(avail(DayOfWeek.FRIDAY, 9, 23)));
        ShiftState satMorning = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.plusDays(1),
                ist(FRI.plusDays(1), 8, 30), ist(FRI.plusDays(1), 13, 0), false, e.id(), List.of());
        ShiftState target = friDinner(null, List.of()); // ends 23:00 -> 9h30m = 570m < 600m

        assertThat(checker.checkShiftAssignment(e, target, List.of(target, satMorning), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.INSUFFICIENT_REST);

        ShiftState satExact = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.plusDays(1),
                ist(FRI.plusDays(1), 9, 0), ist(FRI.plusDays(1), 13, 0), false, e.id(), List.of()); // exactly 600m
        assertThat(checker.checkShiftAssignment(e, target, List.of(target, satExact), UUID.randomUUID(), POLICY, null)).isEmpty();
    }

    @Test
    void h6EnforcesDailyAndStrict48HourWeeklyHardCap() {
        List<AvailabilityWindow> windows = List.of(avail(DayOfWeek.FRIDAY, 0, 23));
        EmployeeState e = emp("Maya", true, Map.of(), windows);
        ShiftState target = friDinner(null, List.of()); // 360m

        // Daily cap: 240m + 360m = 600m > 540m (9h); also triggers rest gap inside 24h
        ShiftState sameDay = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI, ist(FRI, 6, 0), ist(FRI, 10, 0), false, e.id(), List.of());
        assertThat(checker.checkShiftAssignment(e, target, List.of(sameDay, target), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).contains(ViolationCode.MAX_DAILY_EXCEEDED);

        // Weekly hard cap: 4 * 9h (2160m) + 1 * 7h (420m) = 2580m (43h) + 360m = 2940m (49h) > 2880m (48h)
        ShiftState mon = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.minusDays(4), ist(FRI.minusDays(4), 9, 0), ist(FRI.minusDays(4), 18, 0), false, e.id(), List.of());
        ShiftState tue = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.minusDays(3), ist(FRI.minusDays(3), 9, 0), ist(FRI.minusDays(3), 18, 0), false, e.id(), List.of());
        ShiftState wed = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.minusDays(2), ist(FRI.minusDays(2), 9, 0), ist(FRI.minusDays(2), 18, 0), false, e.id(), List.of());
        ShiftState thu = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.minusDays(1), ist(FRI.minusDays(1), 9, 0), ist(FRI.minusDays(1), 18, 0), false, e.id(), List.of());
        ShiftState sun = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.plusDays(2), ist(FRI.plusDays(2), 9, 0), ist(FRI.plusDays(2), 16, 0), false, e.id(), List.of());

        assertThat(checker.checkShiftAssignment(e, target, List.of(mon, tue, wed, thu, sun, target), UUID.randomUUID(), POLICY, null))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.MAX_WEEKLY_EXCEEDED);

        // Exactly 48h (2880m): reduce Sunday to 6h (360m) -> 2160 + 360 + 360 = 2880m -> ALLOWED!
        ShiftState sun6 = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.plusDays(2), ist(FRI.plusDays(2), 9, 0), ist(FRI.plusDays(2), 15, 0), false, e.id(), List.of());
        assertThat(checker.checkShiftAssignment(e, target, List.of(mon, tue, wed, thu, sun6, target), UUID.randomUUID(), POLICY, null)).isEmpty();
    }

    @Test
    void dutyReassignmentAndValidatePlanCheckOnDutyCoverage() {
        EmployeeState absent = emp("Vikram", true, Map.of(), List.of());
        ShiftDutyState duty = grillDuty().withAssignedEmployee(absent.id());
        EmployeeState helper = emp("Helper", true, Map.of(SKILL_GRILL, new SkillGrant(2, false, null)), List.of(avail(DayOfWeek.FRIDAY, 9, 23)));
        ShiftState shift = friDinner(absent.id(), List.of(duty));

        // Not on duty -> rejected
        assertThat(checker.checkDutyReassignment(helper, shift, duty, List.of(shift), absent.id(), POLICY))
                .extracting(ConstraintViolation::code).containsExactly(ViolationCode.TIME_OVERLAP);

        // On duty covering full window -> accepted
        ShiftState helperShift = new ShiftState(UUID.randomUUID(), Department.BAR, FRI, ist(FRI, 16, 0), ist(FRI, 23, 30), false, helper.id(), List.of());
        PlanningSnapshot snapshot = new PlanningSnapshot(POLICY, shift.id(), absent.id(), List.of(absent, helper), List.of(shift, helperShift));
        PlanAction action = new PlanAction(1, ChangeType.REASSIGN_RESPONSIBILITY, shift.id(), duty.shiftResponsibilityId(), absent.id(), helper.id(), 0, "Share duty");
        assertThat(checker.validatePlan(snapshot, List.of(action))).isEmpty();

        // Full-shift validatePlan also passes
        EmployeeState direct = emp("Direct", true, Map.of(SKILL_GRILL, new SkillGrant(2, false, null)), List.of(avail(DayOfWeek.FRIDAY, 9, 23)));
        PlanningSnapshot directSnap = new PlanningSnapshot(POLICY, shift.id(), absent.id(), List.of(absent, direct), List.of(shift));
        PlanAction assign = new PlanAction(1, ChangeType.ASSIGN_SHIFT, shift.id(), null, absent.id(), direct.id(), 360, "Cover");
        assertThat(checker.validatePlan(directSnap, List.of(assign))).isEmpty();
    }

    @Test
    void coversRemainingHardConstraintAndValidatePlanEdgeBranches() {
        // 1. Unskilled duty (requiredSkillId == null) passes H4; shift in another ISO week ignored by H6
        ShiftDutyState unskilled = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Runner", Criticality.LOW, null, 1, false, true, null);
        ShiftDutyState skilled = grillDuty();
        EmployeeState worker = emp("Worker", true, Map.of(SKILL_GRILL, new SkillGrant(2, false, null)),
                List.of(
                        // Non-overlapping DATE_UNAVAILABLE before & after shift (tests anyOverlaps false arms)
                        new AvailabilityWindow(AvailabilityType.DATE_UNAVAILABLE, null, FRI, LocalTime.of(8, 0), LocalTime.of(10, 0)),
                        new AvailabilityWindow(AvailabilityType.DATE_UNAVAILABLE, null, FRI, LocalTime.of(23, 0), LocalTime.MAX),
                        // Middle DATE_AVAILABLE (18-20) leaves start (17-18) & end (20-23) checked against RECURRING_AVAILABLE
                        new AvailabilityWindow(AvailabilityType.DATE_AVAILABLE, null, FRI, LocalTime.of(18, 0), LocalTime.of(20, 0)),
                        avail(DayOfWeek.FRIDAY, 17, 23)
                ));
        ShiftState friShift = friDinner(null, List.of(unskilled, skilled));
        ShiftState nextWeekShift = new ShiftState(UUID.randomUUID(), Department.KITCHEN, FRI.plusDays(10),
                ist(FRI.plusDays(10), 10, 0), ist(FRI.plusDays(10), 18, 0), false, worker.id(), List.of());

        assertThat(checker.checkShiftAssignment(worker, friShift, List.of(friShift, nextWeekShift), UUID.randomUUID(), POLICY, null))
                .isEmpty();

        // 2. validatePlan REASSIGN_SHIFT + multi-duty REASSIGN_RESPONSIBILITY + unknown refs
        EmployeeState absent = emp("Absent", true, Map.of(), List.of());
        ShiftDutyState unskilledOwned = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Runner", Criticality.LOW, null, 1, false, true, absent.id());
        ShiftDutyState skilledOwned = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Grill Lead", Criticality.CRITICAL, SKILL_GRILL, 2, false, true, absent.id());
        ShiftState ownedFriShift = friDinner(absent.id(), List.of(unskilledOwned, skilledOwned));
        ShiftState hostShift = new ShiftState(UUID.randomUUID(), Department.BAR, FRI, ist(FRI, 16, 0), ist(FRI, 23, 30), false, worker.id(), List.of());
        PlanningSnapshot snap = new PlanningSnapshot(POLICY, ownedFriShift.id(), absent.id(), List.of(absent, worker), List.of(ownedFriShift, hostShift));

        PlanAction reassignShift = new PlanAction(1, ChangeType.REASSIGN_SHIFT, ownedFriShift.id(), null, absent.id(), worker.id(), 0, "Move");
        assertThat(checker.validatePlan(snap, List.of(reassignShift)))
                .extracting(ConstraintViolation::code).contains(ViolationCode.TIME_OVERLAP);

        PlanAction shareOneOfTwo = new PlanAction(1, ChangeType.REASSIGN_RESPONSIBILITY, ownedFriShift.id(), unskilledOwned.shiftResponsibilityId(), absent.id(), worker.id(), 0, "Share 1");
        assertThat(checker.validatePlan(snap, List.of(shareOneOfTwo))).isEmpty();

        PlanAction badShift = new PlanAction(1, ChangeType.ASSIGN_SHIFT, UUID.randomUUID(), null, absent.id(), worker.id(), 360, "Bad");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(badShift)))
                .isInstanceOf(IllegalArgumentException.class);

        PlanAction badEmp = new PlanAction(1, ChangeType.ASSIGN_SHIFT, ownedFriShift.id(), null, absent.id(), UUID.randomUUID(), 360, "Bad");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(badEmp)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validatePlanRejectsMismatchedFromEmployeeDuplicateAndConflictingActions() {
        EmployeeState absent = emp("Absent", true, Map.of(), List.of());
        EmployeeState other = emp("Other", true, Map.of(SKILL_GRILL, new SkillGrant(2, false, null)), List.of(avail(DayOfWeek.FRIDAY, 9, 23)));
        ShiftDutyState duty = new ShiftDutyState(UUID.randomUUID(), UUID.randomUUID(), "Grill", Criticality.CRITICAL, SKILL_GRILL, 2, false, true, absent.id());
        ShiftState shift = friDinner(absent.id(), List.of(duty));
        PlanningSnapshot snap = new PlanningSnapshot(POLICY, shift.id(), absent.id(), List.of(absent, other), List.of(shift));

        // 1. Mismatched fromEmployeeId on shift action
        PlanAction wrongFromShift = new PlanAction(1, ChangeType.ASSIGN_SHIFT, shift.id(), null, other.id(), other.id(), 360, "Stale");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(wrongFromShift)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("fromEmployeeId");

        // 2. Mismatched fromEmployeeId on duty action
        PlanAction wrongFromDuty = new PlanAction(1, ChangeType.REASSIGN_RESPONSIBILITY, shift.id(), duty.shiftResponsibilityId(), other.id(), other.id(), 0, "Stale");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(wrongFromDuty)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("fromEmployeeId");

        // 3. Duplicate shift-level actions on same shift
        PlanAction dupShift1 = new PlanAction(1, ChangeType.ASSIGN_SHIFT, shift.id(), null, absent.id(), other.id(), 360, "1");
        PlanAction dupShift2 = new PlanAction(2, ChangeType.REASSIGN_SHIFT, shift.id(), null, absent.id(), other.id(), 360, "2");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(dupShift1, dupShift2)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate shift-level");

        // 4. Duplicate duty action on same responsibility
        PlanAction dupDuty1 = new PlanAction(1, ChangeType.REASSIGN_RESPONSIBILITY, shift.id(), duty.shiftResponsibilityId(), absent.id(), other.id(), 0, "1");
        PlanAction dupDuty2 = new PlanAction(2, ChangeType.REASSIGN_RESPONSIBILITY, shift.id(), duty.shiftResponsibilityId(), absent.id(), other.id(), 0, "2");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(dupDuty1, dupDuty2)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate duty");

        // 5. Conflicting shift-level + duty-level actions on same shift (both orders)
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(dupShift1, dupDuty1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Conflicting");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(dupDuty1, dupShift1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Conflicting");

        // 6. Shift action with stray shiftResponsibilityId / duty action with null or unknown id
        PlanAction strayDutyOnShift = new PlanAction(1, ChangeType.ASSIGN_SHIFT, shift.id(), duty.shiftResponsibilityId(), absent.id(), other.id(), 360, "Stray");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(strayDutyOnShift)))
                .isInstanceOf(IllegalArgumentException.class);
        PlanAction nullDutyId = new PlanAction(1, ChangeType.REASSIGN_RESPONSIBILITY, shift.id(), null, absent.id(), other.id(), 0, "Null");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(nullDutyId)))
                .isInstanceOf(IllegalArgumentException.class);
        PlanAction unknownDutyId = new PlanAction(1, ChangeType.REASSIGN_RESPONSIBILITY, shift.id(), UUID.randomUUID(), absent.id(), other.id(), 0, "Unknown");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> checker.validatePlan(snap, List.of(unknownDutyId)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unknown duty");
    }

    @Test
    void h2TreatsPostgresPrecisionEndOfDayAsMidnightAcrossNonUtcJvmTimezone() {
        ShiftState overnight = new ShiftState(
                UUID.randomUUID(), Department.BAR, FRI, ist(FRI, 22, 0), ist(FRI.plusDays(1), 2, 0), true, null, List.of());
        AvailabilityWindow satEarly = new AvailabilityWindow(
                AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.SATURDAY, null, LocalTime.of(0, 0), LocalTime.of(3, 0));

        List<LocalTime> endOfDayVariants = List.of(
                LocalTime.of(23, 59, 59),
                LocalTime.of(23, 59, 59, 999_000_000),
                LocalTime.of(23, 59, 59, 999_999_000),
                LocalTime.MAX
        );

        java.util.TimeZone previous = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
            for (LocalTime eod : endOfDayVariants) {
                AvailabilityWindow friLate = new AvailabilityWindow(
                        AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, null, LocalTime.of(21, 0), eod);
                EmployeeState employee = emp("Overnight", true, Map.of(), List.of(friLate, satEarly));
                assertThat(checker.checkShiftAssignment(employee, overnight, List.of(overnight), UUID.randomUUID(), POLICY, null))
                        .as("End-of-day precision variant %s must cover midnight in H2", eod)
                        .isEmpty();
            }

            // 23:59:00 stops one minute before midnight and must fail H2
            AvailabilityWindow friEarlyStop = new AvailabilityWindow(
                    AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, null, LocalTime.of(21, 0), LocalTime.of(23, 59, 0));
            assertThat(checker.checkShiftAssignment(
                    emp("StopsEarly", true, Map.of(), List.of(friEarlyStop, satEarly)),
                    overnight, List.of(overnight), UUID.randomUUID(), POLICY, null))
                    .extracting(ConstraintViolation::code).containsExactly(ViolationCode.EMPLOYEE_UNAVAILABLE);
        } finally {
            java.util.TimeZone.setDefault(previous);
        }
    }
}
