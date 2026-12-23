package com.crewsync.recovery;

import com.crewsync.engine.fairness.FairnessCalculator;
import com.crewsync.engine.model.Department;
import com.crewsync.engine.model.EmployeeState;
import com.crewsync.scheduling.Shift;
import com.crewsync.scheduling.ShiftRepository;
import com.crewsync.seed.WorkloadLedger;
import com.crewsync.seed.WorkloadLedgerRepository;
import com.crewsync.settings.RestaurantSettings;
import com.crewsync.settings.RestaurantSettingsRepository;
import com.crewsync.shared.ApiException;
import com.crewsync.workforce.Employee;
import com.crewsync.workforce.EmployeeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Computes live fairness summaries directly from persisted shifts and workload_ledger
 * using the pure-Java {@link FairnessCalculator} — zero duplicate formulas and zero double-counting.
 */
@Service
public class FairnessService {

    private final RestaurantSettingsRepository settingsRepository;
    private final EmployeeRepository employeeRepository;
    private final ShiftRepository shiftRepository;
    private final WorkloadLedgerRepository workloadLedgerRepository;
    private final FairnessCalculator fairnessCalculator;
    private final Clock clock;

    public FairnessService(RestaurantSettingsRepository settingsRepository,
                           EmployeeRepository employeeRepository,
                           ShiftRepository shiftRepository,
                           WorkloadLedgerRepository workloadLedgerRepository,
                           FairnessCalculator fairnessCalculator,
                           Clock clock) {
        this.settingsRepository = settingsRepository;
        this.employeeRepository = employeeRepository;
        this.shiftRepository = shiftRepository;
        this.workloadLedgerRepository = workloadLedgerRepository;
        this.fairnessCalculator = fairnessCalculator;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public RecoveryDtos.FairnessSummaryResponse summarize(Integer daysOverride, UUID selfEmployeeIdFilter) {
        RestaurantSettings settings = settingsRepository.findById(RestaurantSettings.SINGLETON_ID)
                .orElseThrow(() -> ApiException.notFound("Restaurant settings have not been initialized."));
        int lookbackDays = daysOverride != null ? daysOverride : settings.getFairnessLookbackDays();
        if (lookbackDays < 1 || lookbackDays > 90) {
            throw ApiException.businessRule("INVALID_LOOKBACK_DAYS", "days must be between 1 and 90.");
        }

        ZoneId zoneId = ZoneId.of(settings.getTimezone());
        LocalDate today = LocalDate.now(clock.withZone(zoneId));
        LocalDate weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate weekEnd = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));

        // Strictly prior lookback window keeps historical ledger entries separate from current scheduled shifts
        LocalDate lookbackStart = today.minusDays(lookbackDays);
        LocalDate lookbackEnd = today.minusDays(1);

        List<Employee> employees = selfEmployeeIdFilter != null
                ? employeeRepository.findById(selfEmployeeIdFilter).map(List::of).orElseGet(List::of)
                : employeeRepository.findAllByOrderByEmployeeCodeAsc();

        List<Shift> weekShifts = shiftRepository.findActiveInDateWindow(weekStart, weekEnd);
        Map<UUID, Integer> scheduledByEmp = new HashMap<>();
        for (Shift s : weekShifts) {
            if (s.getAssignedEmployeeId() != null) {
                int mins = Math.toIntExact(Duration.between(s.getStartAt(), s.getEndAt()).toMinutes());
                scheduledByEmp.merge(s.getAssignedEmployeeId(), mins, Integer::sum);
            }
        }

        List<WorkloadLedger> ledgerRows = workloadLedgerRepository.findByEventDateBetween(lookbackStart, lookbackEnd);
        Map<UUID, Integer> extraByEmp = new HashMap<>();
        for (WorkloadLedger row : ledgerRows) {
            extraByEmp.merge(row.getEmployeeId(), row.getMinutesDelta(), Integer::sum);
        }

        List<RecoveryDtos.EmployeeFairnessItem> items = employees.stream()
                .map(e -> {
                    int scheduledMin = scheduledByEmp.getOrDefault(e.getId(), 0);
                    int recentExtraMin = Math.max(0, extraByEmp.getOrDefault(e.getId(), 0));
                    EmployeeState state = new EmployeeState(
                            e.getId(),
                            e.getFullName(),
                            Department.valueOf(e.getDepartment().name()),
                            e.isActive(),
                            e.getTargetWeeklyMinutes(),
                            e.getMaxWeeklyMinutesOverride(),
                            Map.of(),
                            List.of(),
                            recentExtraMin
                    );
                    double burden = Math.round(fairnessCalculator.burdenIndex(state, scheduledMin, lookbackDays) * 1000.0) / 1000.0;
                    return new RecoveryDtos.EmployeeFairnessItem(
                            e.getId(),
                            e.getEmployeeCode(),
                            e.getFullName(),
                            e.getDepartment(),
                            e.getTargetWeeklyMinutes(),
                            scheduledMin,
                            recentExtraMin,
                            burden
                    );
                })
                .toList();

        return new RecoveryDtos.FairnessSummaryResponse(lookbackDays, weekStart, weekEnd, items);
    }
}
