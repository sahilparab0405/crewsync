package com.crewsync.engine.constraint;

import com.crewsync.engine.api.PlanAction;
import com.crewsync.engine.model.AvailabilityType;
import com.crewsync.engine.model.AvailabilityWindow;
import com.crewsync.engine.model.EmployeeState;
import com.crewsync.engine.model.PlanningSnapshot;
import com.crewsync.engine.model.PolicyConfig;
import com.crewsync.engine.model.ShiftDutyState;
import com.crewsync.engine.model.ShiftState;
import com.crewsync.engine.model.SkillGrant;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Evaluates hard operational constraints (H1–H6).
 *
 * <p>No soft score (overtime, perturbation, fairness) can ever compensate for a violation here.
 */
public final class HardConstraintChecker {

    private record TimeSegment(LocalDate date, LocalTime start, LocalTime end) {}

    private record MinuteRange(int startMin, int endMin) {}

    public record IsoWeekKey(int year, int week) {}

    /**
     * Checks assigning {@code employee} to full {@code targetShift} (and all its duties),
     * treating {@code excludedShiftId} (if non-null) as already vacated by {@code employee}.
     */
    public List<ConstraintViolation> checkShiftAssignment(
            EmployeeState employee,
            ShiftState targetShift,
            List<ShiftState> currentShifts,
            UUID absentEmployeeId,
            PolicyConfig policy,
            UUID excludedShiftId
    ) {
        List<ConstraintViolation> violations = new ArrayList<>();

        checkActiveAndNotAbsent(employee, absentEmployeeId, targetShift.id(), violations);
        checkAvailability(employee, targetShift, policy.timezone(), violations);
        checkSkillsForDuties(employee, targetShift.id(), targetShift.shiftDate(), targetShift.duties(), violations);

        List<ShiftState> employeeShifts = new ArrayList<>();
        for (ShiftState shift : currentShifts) {
            if (shift.id().equals(targetShift.id()) || shift.id().equals(excludedShiftId)) {
                continue;
            }
            if (employee.id().equals(shift.assignedEmployeeId())) {
                employeeShifts.add(shift);
            }
        }

        checkOverlap(employee.id(), targetShift, employeeShifts, violations);

        employeeShifts.add(targetShift);
        checkRest(employee.id(), employeeShifts, policy.minRestMinutes(), violations);
        checkHourCaps(employee, employeeShifts, targetShift.shiftDate(), policy, violations);

        return violations;
    }

    /**
     * Checks assigning a single {@code duty} on {@code hostShift} to an already-on-duty employee.
     */
    public List<ConstraintViolation> checkDutyReassignment(
            EmployeeState employee,
            ShiftState hostShift,
            ShiftDutyState duty,
            List<ShiftState> currentShifts,
            UUID absentEmployeeId,
            PolicyConfig policy
    ) {
        List<ConstraintViolation> violations = new ArrayList<>();
        checkActiveAndNotAbsent(employee, absentEmployeeId, hostShift.id(), violations);
        checkAvailability(employee, hostShift, policy.timezone(), violations);
        checkSkillsForDuties(employee, hostShift.id(), hostShift.shiftDate(), List.of(duty), violations);

        boolean coversFullWindow = currentShifts.stream()
                .filter(s -> employee.id().equals(s.assignedEmployeeId()) && !s.id().equals(hostShift.id()))
                .anyMatch(s -> !s.startAt().isAfter(hostShift.startAt()) && !s.endAt().isBefore(hostShift.endAt()));
        if (!coversFullWindow) {
            violations.add(new ConstraintViolation(
                    "H3", ViolationCode.TIME_OVERLAP, employee.id(), hostShift.id(),
                    employee.name() + " is not on duty covering the full shift window."
            ));
        }
        return violations;
    }

    /**
     * Re-validates a complete proposed list of actions against a fresh {@link PlanningSnapshot}
     * (used by commit-time revalidation in Phase 4 and independent checks in tests).
     */
    public List<ConstraintViolation> validatePlan(PlanningSnapshot snapshot, List<PlanAction> actions) {
        Map<UUID, ShiftState> originalShiftMap = new HashMap<>();
        Map<UUID, ShiftState> shiftMap = new HashMap<>();
        for (ShiftState s : snapshot.shifts()) {
            originalShiftMap.put(s.id(), s);
            shiftMap.put(s.id(), s);
        }
        Map<UUID, EmployeeState> empMap = snapshot.employeesById();
        List<ConstraintViolation> violations = new ArrayList<>();

        Set<UUID> wholeShiftActionIds = new HashSet<>();
        Set<UUID> dutyActionShiftIds = new HashSet<>();
        Set<UUID> dutyActionIds = new HashSet<>();

        for (PlanAction action : actions) {
            ShiftState originalShift = originalShiftMap.get(action.shiftId());
            ShiftState shift = shiftMap.get(action.shiftId());
            EmployeeState emp = empMap.get(action.toEmployeeId());
            if (originalShift == null || emp == null) {
                throw new IllegalArgumentException("Action references unknown shift or employee");
            }
            switch (action.changeType()) {
                case ASSIGN_SHIFT, REASSIGN_SHIFT -> {
                    if (action.shiftResponsibilityId() != null) {
                        throw new IllegalArgumentException("Shift-level action must not specify shiftResponsibilityId");
                    }
                    if (!wholeShiftActionIds.add(shift.id())) {
                        throw new IllegalArgumentException("Duplicate shift-level action for shift: " + shift.id());
                    }
                    if (dutyActionShiftIds.contains(shift.id())) {
                        throw new IllegalArgumentException("Conflicting shift-level and duty-level actions for shift: " + shift.id());
                    }
                    if (!Objects.equals(action.fromEmployeeId(), originalShift.assignedEmployeeId())) {
                        throw new IllegalArgumentException("Action fromEmployeeId does not match current shift assignee");
                    }
                    shiftMap.put(shift.id(), shift.withAssignedEmployee(emp.id()));
                }
                case REASSIGN_RESPONSIBILITY -> {
                    if (action.shiftResponsibilityId() == null) {
                        throw new IllegalArgumentException("Duty reassignment requires shiftResponsibilityId");
                    }
                    if (wholeShiftActionIds.contains(shift.id())) {
                        throw new IllegalArgumentException("Conflicting shift-level and duty-level actions for shift: " + shift.id());
                    }
                    if (!dutyActionIds.add(action.shiftResponsibilityId())) {
                        throw new IllegalArgumentException("Duplicate duty action for shiftResponsibilityId: " + action.shiftResponsibilityId());
                    }
                    ShiftDutyState originalDuty = originalShift.duties().stream()
                            .filter(d -> d.shiftResponsibilityId().equals(action.shiftResponsibilityId()))
                            .findFirst()
                            .orElseThrow(() -> new IllegalArgumentException("Action references unknown duty"));
                    if (!Objects.equals(action.fromEmployeeId(), originalDuty.assignedEmployeeId())) {
                        throw new IllegalArgumentException("Action fromEmployeeId does not match current duty assignee");
                    }
                    dutyActionShiftIds.add(shift.id());
                    List<ShiftDutyState> updatedDuties = shift.duties().stream()
                            .map(d -> d.shiftResponsibilityId().equals(action.shiftResponsibilityId())
                                    ? d.withAssignedEmployee(emp.id())
                                    : d)
                            .toList();
                    shiftMap.put(shift.id(), shift.withDuties(updatedDuties));
                }
            }
        }

        List<ShiftState> resultingShifts = List.copyOf(shiftMap.values());
        for (PlanAction action : actions) {
            EmployeeState emp = empMap.get(action.toEmployeeId());
            ShiftState shift = shiftMap.get(action.shiftId());
            switch (action.changeType()) {
                case ASSIGN_SHIFT, REASSIGN_SHIFT -> {
                    List<ShiftState> empShifts = resultingShifts.stream()
                            .filter(s -> emp.id().equals(s.assignedEmployeeId()))
                            .toList();
                    List<ShiftState> others = empShifts.stream()
                            .filter(s -> !s.id().equals(shift.id()))
                            .toList();
                    checkActiveAndNotAbsent(emp, snapshot.absentEmployeeId(), shift.id(), violations);
                    checkAvailability(emp, shift, snapshot.policy().timezone(), violations);
                    checkSkillsForDuties(emp, shift.id(), shift.shiftDate(), shift.duties(), violations);
                    checkOverlap(emp.id(), shift, others, violations);
                    checkRest(emp.id(), empShifts, snapshot.policy().minRestMinutes(), violations);
                    checkHourCaps(emp, empShifts, shift.shiftDate(), snapshot.policy(), violations);
                }
                case REASSIGN_RESPONSIBILITY -> {
                    ShiftDutyState duty = shift.duties().stream()
                            .filter(d -> d.shiftResponsibilityId().equals(action.shiftResponsibilityId()))
                            .findFirst()
                            .orElseThrow(() -> new IllegalArgumentException("Action references unknown duty"));
                    violations.addAll(checkDutyReassignment(
                            emp, shift, duty, resultingShifts, snapshot.absentEmployeeId(), snapshot.policy()
                    ));
                }
            }
        }
        return violations;
    }

    private void checkActiveAndNotAbsent(EmployeeState employee,
                                         UUID absentEmployeeId,
                                         UUID shiftId,
                                         List<ConstraintViolation> out) {
        if (!employee.active()) {
            out.add(new ConstraintViolation(
                    "H1", ViolationCode.EMPLOYEE_INACTIVE, employee.id(), shiftId,
                    employee.name() + " is inactive."
            ));
        }
        if (employee.id().equals(absentEmployeeId)) {
            out.add(new ConstraintViolation(
                    "H1", ViolationCode.EMPLOYEE_ABSENT, employee.id(), shiftId,
                    employee.name() + " is the absent employee."
            ));
        }
    }

    /**
     * Strict opt-in availability (D-01):
     * Precedence: DATE_UNAVAILABLE > DATE_AVAILABLE > RECURRING_UNAVAILABLE > RECURRING_AVAILABLE > NOT eligible.
     */
    private void checkAvailability(EmployeeState employee,
                                   ShiftState shift,
                                   ZoneId zoneId,
                                   List<ConstraintViolation> out) {
        List<TimeSegment> segments = splitIntoLocalSegments(shift.startAt(), shift.endAt(), zoneId);
        for (TimeSegment seg : segments) {
            if (!isSegmentAvailable(employee.availabilityWindows(), seg)) {
                out.add(new ConstraintViolation(
                        "H2", ViolationCode.EMPLOYEE_UNAVAILABLE, employee.id(), shift.id(),
                        employee.name() + " does not have valid opt-in availability for " + seg.date() + "."
                ));
                return;
            }
        }
    }

    private boolean isSegmentAvailable(List<AvailabilityWindow> windows, TimeSegment seg) {
        int segStart = toStartMinuteOfDay(seg.start());
        int segEnd = toEndMinuteOfDay(seg.end());
        MinuteRange fullSeg = new MinuteRange(segStart, segEnd);

        List<MinuteRange> dateUnavail = collectRanges(windows, seg.date(), AvailabilityType.DATE_UNAVAILABLE);
        if (anyOverlaps(dateUnavail, fullSeg)) {
            return false;
        }

        List<MinuteRange> dateAvail = mergeRanges(collectRanges(windows, seg.date(), AvailabilityType.DATE_AVAILABLE));
        List<MinuteRange> notCoveredByDateAvail = subtractRanges(fullSeg, dateAvail);
        if (notCoveredByDateAvail.isEmpty()) {
            return true;
        }

        List<MinuteRange> recUnavail = collectRanges(windows, seg.date(), AvailabilityType.RECURRING_UNAVAILABLE);
        List<MinuteRange> recAvail = mergeRanges(collectRanges(windows, seg.date(), AvailabilityType.RECURRING_AVAILABLE));

        for (MinuteRange remaining : notCoveredByDateAvail) {
            if (anyOverlaps(recUnavail, remaining)) {
                return false;
            }
            if (!isFullyCovered(remaining, recAvail)) {
                return false;
            }
        }
        return true;
    }

    private void checkOverlap(UUID employeeId,
                              ShiftState targetShift,
                              List<ShiftState> otherShifts,
                              List<ConstraintViolation> out) {
        for (ShiftState other : otherShifts) {
            if (targetShift.overlaps(other)) {
                out.add(new ConstraintViolation(
                        "H3", ViolationCode.TIME_OVERLAP, employeeId, targetShift.id(),
                        "Overlaps existing shift " + other.id() + "."
                ));
                return;
            }
        }
    }

    private void checkSkillsForDuties(EmployeeState employee,
                                      UUID shiftId,
                                      LocalDate shiftDate,
                                      List<ShiftDutyState> duties,
                                      List<ConstraintViolation> out) {
        for (ShiftDutyState duty : duties) {
            if (duty.requiredSkillId() == null) {
                continue;
            }
            SkillGrant grant = employee.skills().get(duty.requiredSkillId());
            if (grant == null) {
                out.add(new ConstraintViolation(
                        "H4", ViolationCode.SKILL_MISSING, employee.id(), shiftId,
                        employee.name() + " lacks required skill for " + duty.name() + "."
                ));
                continue;
            }
            if (grant.proficiencyLevel() < duty.minProficiency()) {
                out.add(new ConstraintViolation(
                        "H4", ViolationCode.PROFICIENCY_LOW, employee.id(), shiftId,
                        employee.name() + " proficiency " + grant.proficiencyLevel() + " is below required " + duty.minProficiency() + "."
                ));
                continue;
            }
            if (duty.requiresCertification()) {
                if (!grant.certified()) {
                    out.add(new ConstraintViolation(
                            "H4", ViolationCode.CERT_MISSING, employee.id(), shiftId,
                            employee.name() + " lacks certification for " + duty.name() + "."
                    ));
                } else if (!grant.isCertificationValidOn(shiftDate)) {
                    out.add(new ConstraintViolation(
                            "H4", ViolationCode.CERT_EXPIRED, employee.id(), shiftId,
                            employee.name() + " certification expired on " + grant.expiresAt() + "."
                    ));
                }
            }
        }
    }

    private void checkRest(UUID employeeId,
                           List<ShiftState> shifts,
                           int minRestMinutes,
                           List<ConstraintViolation> out) {
        List<ShiftState> sorted = new ArrayList<>(shifts);
        sorted.sort(Comparator.comparing(ShiftState::startAt));
        for (int i = 1; i < sorted.size(); i++) {
            ShiftState prev = sorted.get(i - 1);
            ShiftState curr = sorted.get(i);
            long gapMinutes = Duration.between(prev.endAt(), curr.startAt()).toMinutes();
            if (gapMinutes >= 0 && gapMinutes < minRestMinutes) {
                out.add(new ConstraintViolation(
                        "H5", ViolationCode.INSUFFICIENT_REST, employeeId, curr.id(),
                        "Rest gap is " + gapMinutes + "m (< " + minRestMinutes + "m required)."
                ));
                return;
            }
        }
    }

    private void checkHourCaps(EmployeeState employee,
                               List<ShiftState> shifts,
                               LocalDate targetDate,
                               PolicyConfig policy,
                               List<ConstraintViolation> out) {
        int dailyMinutes = 0;
        IsoWeekKey targetWeek = isoWeek(targetDate);
        int weeklyMinutes = 0;
        for (ShiftState shift : shifts) {
            if (shift.shiftDate().equals(targetDate)) {
                dailyMinutes += shift.durationMinutes();
            }
            if (isoWeek(shift.shiftDate()).equals(targetWeek)) {
                weeklyMinutes += shift.durationMinutes();
            }
        }
        if (dailyMinutes > policy.maxDailyMinutes()) {
            out.add(new ConstraintViolation(
                    "H6", ViolationCode.MAX_DAILY_EXCEEDED, employee.id(), null,
                    employee.name() + " daily minutes " + dailyMinutes + " exceed cap " + policy.maxDailyMinutes() + "."
            ));
        }
        int maxWeekly = employee.effectiveMaxWeeklyMinutes(policy.maxWeeklyMinutes());
        if (weeklyMinutes > maxWeekly) {
            out.add(new ConstraintViolation(
                    "H6", ViolationCode.MAX_WEEKLY_EXCEEDED, employee.id(), null,
                    employee.name() + " weekly minutes " + weeklyMinutes + " exceed cap " + maxWeekly + "."
            ));
        }
    }

    public static IsoWeekKey isoWeekKey(LocalDate date) {
        return isoWeek(date);
    }

    private static IsoWeekKey isoWeek(LocalDate date) {
        WeekFields wf = WeekFields.ISO;
        return new IsoWeekKey(date.get(wf.weekBasedYear()), date.get(wf.weekOfWeekBasedYear()));
    }

    private List<TimeSegment> splitIntoLocalSegments(Instant startAt, Instant endAt, ZoneId zoneId) {
        List<TimeSegment> segments = new ArrayList<>();
        ZonedDateTime cursor = startAt.atZone(zoneId);
        ZonedDateTime end = endAt.atZone(zoneId);
        while (cursor.toInstant().isBefore(end.toInstant())) {
            LocalDate date = cursor.toLocalDate();
            ZonedDateTime nextMidnight = date.plusDays(1).atStartOfDay(zoneId);
            ZonedDateTime segEnd = end.toInstant().isBefore(nextMidnight.toInstant()) ? end : nextMidnight;
            LocalTime localEnd = segEnd.toLocalDate().equals(date) ? segEnd.toLocalTime() : LocalTime.MAX;
            segments.add(new TimeSegment(date, cursor.toLocalTime(), localEnd));
            cursor = segEnd;
        }
        return segments;
    }

    private int toStartMinuteOfDay(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }

    private int toEndMinuteOfDay(LocalTime time) {
        return isEndOfDay(time) ? 1440 : time.getHour() * 60 + time.getMinute();
    }

    /** Treats 23:59:59 at any sub-second precision (including LocalTime.MAX) as midnight (minute 1440). */
    private static boolean isEndOfDay(LocalTime time) {
        return time.getHour() == 23 && time.getMinute() == 59 && time.getSecond() == 59;
    }

    private List<MinuteRange> collectRanges(List<AvailabilityWindow> windows, LocalDate date, AvailabilityType type) {
        List<MinuteRange> ranges = new ArrayList<>();
        for (AvailabilityWindow w : windows) {
            if (w.type() == type && w.appliesTo(date)) {
                ranges.add(new MinuteRange(toStartMinuteOfDay(w.startTime()), toEndMinuteOfDay(w.endTime())));
            }
        }
        return ranges;
    }

    private List<MinuteRange> mergeRanges(List<MinuteRange> input) {
        if (input.isEmpty()) {
            return List.of();
        }
        List<MinuteRange> sorted = new ArrayList<>(input);
        sorted.sort(Comparator.comparingInt(MinuteRange::startMin));
        List<MinuteRange> merged = new ArrayList<>();
        MinuteRange curr = sorted.get(0);
        for (int i = 1; i < sorted.size(); i++) {
            MinuteRange next = sorted.get(i);
            if (next.startMin() <= curr.endMin()) {
                curr = new MinuteRange(curr.startMin(), Math.max(curr.endMin(), next.endMin()));
            } else {
                merged.add(curr);
                curr = next;
            }
        }
        merged.add(curr);
        return merged;
    }

    private boolean anyOverlaps(List<MinuteRange> ranges, MinuteRange target) {
        for (MinuteRange r : ranges) {
            if (r.startMin() < target.endMin() && target.startMin() < r.endMin()) {
                return true;
            }
        }
        return false;
    }

    private List<MinuteRange> subtractRanges(MinuteRange target, List<MinuteRange> mergedToSubtract) {
        List<MinuteRange> remaining = new ArrayList<>();
        int cursor = target.startMin();
        for (MinuteRange r : mergedToSubtract) {
            if (r.endMin() <= cursor) {
                continue;
            }
            if (r.startMin() >= target.endMin()) {
                break;
            }
            if (r.startMin() > cursor) {
                remaining.add(new MinuteRange(cursor, r.startMin()));
            }
            cursor = Math.max(cursor, r.endMin());
        }
        if (cursor < target.endMin()) {
            remaining.add(new MinuteRange(cursor, target.endMin()));
        }
        return remaining;
    }

    private boolean isFullyCovered(MinuteRange target, List<MinuteRange> mergedCover) {
        for (MinuteRange r : mergedCover) {
            if (r.startMin() <= target.startMin() && r.endMin() >= target.endMin()) {
                return true;
            }
        }
        return false;
    }
}
