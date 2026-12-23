package com.crewsync.engine.model;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

public record PlanningSnapshot(
        PolicyConfig policy,
        UUID absentShiftId,
        UUID absentEmployeeId,
        List<EmployeeState> employees,
        List<ShiftState> shifts
) {
    public PlanningSnapshot {
        Objects.requireNonNull(policy, "policy must not be null");
        Objects.requireNonNull(absentShiftId, "absentShiftId must not be null");
        Objects.requireNonNull(absentEmployeeId, "absentEmployeeId must not be null");
        employees = List.copyOf(employees == null ? List.of() : employees);
        shifts = List.copyOf(shifts == null ? List.of() : shifts);
    }

    public ShiftState absentShift() {
        return shifts.stream()
                .filter(s -> s.id().equals(absentShiftId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("absentShiftId not found in snapshot: " + absentShiftId));
    }

    public Map<UUID, EmployeeState> employeesById() {
        return employees.stream().collect(Collectors.toUnmodifiableMap(EmployeeState::id, Function.identity()));
    }
}
