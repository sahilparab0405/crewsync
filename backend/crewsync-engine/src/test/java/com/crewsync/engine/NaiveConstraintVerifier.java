package com.crewsync.engine;

import com.crewsync.engine.api.CandidatePlan;
import com.crewsync.engine.api.ChangeType;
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
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Deliberately simple, independent, brute-force H1–H6 verifier used ONLY in tests.
 * Checks every minute of availability directly (no interval merging shared with production code)
 * so optimiser bugs cannot hide behind shared helper logic.
 */
public final class NaiveConstraintVerifier {

    public List<String> verifyPlan(PlanningSnapshot snapshot, CandidatePlan plan) {
        List<String> errors = new ArrayList<>();
        PolicyConfig policy = snapshot.policy();
        Map<UUID, EmployeeState> employees = snapshot.employeesById();
        Map<UUID, ShiftState> shifts = new HashMap<>();
        for (ShiftState s : snapshot.shifts()) {
            shifts.put(s.id(), s);
        }

        // Apply actions to a fresh copy
        for (PlanAction action : plan.actions()) {
            ShiftState s = shifts.get(action.shiftId());
            if (s == null) {
                errors.add("Unknown shift: " + action.shiftId());
                return errors;
            }
            if (action.changeType() == ChangeType.ASSIGN_SHIFT || action.changeType() == ChangeType.REASSIGN_SHIFT) {
                shifts.put(s.id(), s.withAssignedEmployee(action.toEmployeeId()));
            } else {
                List<ShiftDutyState> updated = s.duties().stream()
                        .map(d -> d.shiftResponsibilityId().equals(action.shiftResponsibilityId())
                                ? d.withAssignedEmployee(action.toEmployeeId())
                                : d)
                        .toList();
                shifts.put(s.id(), s.withDuties(updated));
            }
        }

        // Check absent shift is fully covered (either reassigned as a whole OR every duty reassigned away from absent employee)
        ShiftState coveredAbsent = shifts.get(snapshot.absentShiftId());
        boolean wholeShiftReassigned = coveredAbsent.assignedEmployeeId() != null
                && !coveredAbsent.assignedEmployeeId().equals(snapshot.absentEmployeeId());
        if (!wholeShiftReassigned) {
            if (coveredAbsent.duties().isEmpty()) {
                errors.add("Absent shift has no duties and was not reassigned");
            }
            for (ShiftDutyState d : coveredAbsent.duties()) {
                if (d.assignedEmployeeId() == null || d.assignedEmployeeId().equals(snapshot.absentEmployeeId())) {
                    errors.add("Absent shift duty uncovered: " + d.name());
                }
            }
        }

        // Verify H1–H6 for every employee touched by any action
        for (PlanAction action : plan.actions()) {
            EmployeeState emp = employees.get(action.toEmployeeId());
            if (emp == null) {
                errors.add("Unknown employee: " + action.toEmployeeId());
                continue;
            }
            // H1
            if (!emp.active()) {
                errors.add("H1 violated: inactive employee " + emp.name());
            }
            if (emp.id().equals(snapshot.absentEmployeeId())) {
                errors.add("H1 violated: absent employee " + emp.name());
            }

            ShiftState target = shifts.get(action.shiftId());
            // H2 (minute-by-minute brute-force strict opt-in check!)
            if (!isEveryMinuteAvailable(emp, target, policy.timezone())) {
                errors.add("H2 violated: " + emp.name() + " unavailable for shift " + target.id());
            }

            // H4
            List<ShiftDutyState> dutiesToCheck = (action.changeType() == ChangeType.REASSIGN_RESPONSIBILITY)
                    ? target.duties().stream().filter(d -> d.shiftResponsibilityId().equals(action.shiftResponsibilityId())).toList()
                    : target.duties();
            for (ShiftDutyState duty : dutiesToCheck) {
                if (duty.requiredSkillId() != null) {
                    SkillGrant grant = emp.skills().get(duty.requiredSkillId());
                    if (grant == null) {
                        errors.add("H4 violated: skill missing for " + emp.name());
                    } else if (grant.proficiencyLevel() < duty.minProficiency()) {
                        errors.add("H4 violated: proficiency low for " + emp.name());
                    } else if (duty.requiresCertification()
                            && (!grant.certified() || (grant.expiresAt() != null && grant.expiresAt().isBefore(target.shiftDate())))) {
                        errors.add("H4 violated: cert invalid/expired for " + emp.name());
                    }
                }
            }

            List<ShiftState> empShifts = shifts.values().stream()
                    .filter(s -> emp.id().equals(s.assignedEmployeeId()))
                    .sorted(Comparator.comparing(ShiftState::startAt))
                    .toList();

            if (action.changeType() == ChangeType.REASSIGN_RESPONSIBILITY) {
                boolean onDuty = empShifts.stream()
                        .anyMatch(s -> !s.startAt().isAfter(target.startAt()) && !s.endAt().isBefore(target.endAt()));
                if (!onDuty) {
                    errors.add("H3 violated: duty-share employee not on duty covering shift window: " + emp.name());
                }
                continue;
            }

            // H3 overlap & H5 rest
            for (int i = 1; i < empShifts.size(); i++) {
                ShiftState a = empShifts.get(i - 1);
                ShiftState b = empShifts.get(i);
                if (a.startAt().isBefore(b.endAt()) && b.startAt().isBefore(a.endAt())) {
                    errors.add("H3 violated: overlap for " + emp.name());
                } else {
                    long rest = Duration.between(a.endAt(), b.startAt()).toMinutes();
                    if (rest < policy.minRestMinutes()) {
                        errors.add("H5 violated: rest " + rest + "m < " + policy.minRestMinutes() + "m for " + emp.name());
                    }
                }
            }

            // H6 daily & weekly caps (hard cap!)
            int daily = empShifts.stream()
                    .filter(s -> s.shiftDate().equals(target.shiftDate()))
                    .mapToInt(ShiftState::durationMinutes)
                    .sum();
            if (daily > policy.maxDailyMinutes()) {
                errors.add("H6 violated: daily " + daily + "m > " + policy.maxDailyMinutes() + "m for " + emp.name());
            }

            WeekFields wf = WeekFields.ISO;
            int ty = target.shiftDate().get(wf.weekBasedYear());
            int tw = target.shiftDate().get(wf.weekOfWeekBasedYear());
            int weekly = empShifts.stream()
                    .filter(s -> s.shiftDate().get(wf.weekBasedYear()) == ty && s.shiftDate().get(wf.weekOfWeekBasedYear()) == tw)
                    .mapToInt(ShiftState::durationMinutes)
                    .sum();
            int maxWeekly = emp.effectiveMaxWeeklyMinutes(policy.maxWeeklyMinutes());
            if (weekly > maxWeekly) {
                errors.add("H6 violated: weekly " + weekly + "m > " + maxWeekly + "m for " + emp.name());
            }
        }
        return errors;
    }

    private boolean isEveryMinuteAvailable(EmployeeState emp, ShiftState shift, ZoneId zone) {
        ZonedDateTime t = shift.startAt().atZone(zone);
        ZonedDateTime end = shift.endAt().atZone(zone);
        while (t.toInstant().isBefore(end.toInstant())) {
            LocalDate date = t.toLocalDate();
            LocalTime time = t.toLocalTime();
            if (matches(emp.availabilityWindows(), date, time, AvailabilityType.DATE_UNAVAILABLE)) {
                return false;
            }
            if (!matches(emp.availabilityWindows(), date, time, AvailabilityType.DATE_AVAILABLE)) {
                if (matches(emp.availabilityWindows(), date, time, AvailabilityType.RECURRING_UNAVAILABLE)) {
                    return false;
                }
                if (!matches(emp.availabilityWindows(), date, time, AvailabilityType.RECURRING_AVAILABLE)) {
                    return false;
                }
            }
            t = t.plusMinutes(1);
        }
        return true;
    }

    private boolean matches(List<AvailabilityWindow> windows, LocalDate date, LocalTime time, AvailabilityType type) {
        for (AvailabilityWindow w : windows) {
            if (w.type() == type && w.appliesTo(date)) {
                if (!time.isBefore(w.startTime()) && (isEndOfDay(w.endTime()) || time.isBefore(w.endTime()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isEndOfDay(LocalTime time) {
        return time.getHour() == 23 && time.getMinute() == 59 && time.getSecond() == 59;
    }
}
