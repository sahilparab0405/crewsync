package com.crewsync.seed;

import com.crewsync.auth.Role;
import com.crewsync.auth.User;
import com.crewsync.auth.UserRepository;
import com.crewsync.scheduling.CoverageStatus;
import com.crewsync.scheduling.Shift;
import com.crewsync.scheduling.ShiftRepository;
import com.crewsync.scheduling.ShiftResponsibility;
import com.crewsync.scheduling.ShiftResponsibilityRepository;
import com.crewsync.scheduling.ShiftStatus;
import com.crewsync.settings.RestaurantSettings;
import com.crewsync.settings.RestaurantSettingsRepository;
import com.crewsync.workforce.AvailabilityEvaluator;
import com.crewsync.workforce.Department;
import com.crewsync.workforce.Employee;
import com.crewsync.workforce.EmployeeAvailability;
import com.crewsync.workforce.EmployeeAvailabilityRepository;
import com.crewsync.workforce.EmployeeRepository;
import com.crewsync.workforce.EmployeeSkill;
import com.crewsync.workforce.EmployeeSkillRepository;
import com.crewsync.workforce.Responsibility;
import com.crewsync.workforce.ResponsibilityRepository;
import com.crewsync.workforce.Skill;
import com.crewsync.workforce.SkillRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.crewsync.seed.HarbourHearthDemoSeeder.FRI;
import static com.crewsync.seed.HarbourHearthDemoSeeder.IST;
import static com.crewsync.seed.HarbourHearthDemoSeeder.SAT;
import static com.crewsync.seed.HarbourHearthDemoSeeder.TUE;
import static com.crewsync.seed.HarbourHearthDemoSeeder.id;
import static org.assertj.core.api.Assertions.assertThat;

class HarbourHearthDemoSeederTest {

    @SuppressWarnings("unchecked")
    private static <R, E, ID> R inMemoryRepo(Class<R> repoType,
                                             Map<ID, E> store,
                                             java.util.function.Function<E, ID> idFn) {
        return (R) Proxy.newProxyInstance(
                repoType.getClassLoader(),
                new Class<?>[]{repoType},
                (proxy, method, args) -> switch (method.getName()) {
                    case "existsById" -> store.containsKey(args[0]);
                    case "findById" -> Optional.ofNullable(store.get(args[0]));
                    case "findByEmailIgnoreCase" -> store.values().stream()
                            .filter(e -> e instanceof User u && u.getEmail().equalsIgnoreCase((String) args[0]))
                            .findFirst();
                    case "save" -> {
                        E entity = (E) args[0];
                        store.put(idFn.apply(entity), entity);
                        yield entity;
                    }
                    case "findAll" -> new ArrayList<>(store.values());
                    case "count" -> (long) store.size();
                    default -> throw new UnsupportedOperationException("Unexpected repo call: " + method.getName());
                }
        );
    }

    @Test
    void seedsExactHarbourHearthDatasetIsIdempotentAndValidatesAllThreeScenarios() {
        Map<Short, RestaurantSettings> settings = new LinkedHashMap<>();
        Map<UUID, Skill> skills = new LinkedHashMap<>();
        Map<UUID, Responsibility> responsibilities = new LinkedHashMap<>();
        Map<UUID, Employee> employees = new LinkedHashMap<>();
        Map<EmployeeSkill.EmployeeSkillId, EmployeeSkill> empSkills = new LinkedHashMap<>();
        Map<UUID, EmployeeAvailability> availability = new LinkedHashMap<>();
        Map<UUID, Shift> shifts = new LinkedHashMap<>();
        Map<UUID, ShiftResponsibility> shiftDuties = new LinkedHashMap<>();
        Map<UUID, User> users = new LinkedHashMap<>();
        Map<UUID, WorkloadLedger> ledger = new LinkedHashMap<>();

        HarbourHearthDemoSeeder seeder = new HarbourHearthDemoSeeder(
                inMemoryRepo(RestaurantSettingsRepository.class, settings, RestaurantSettings::getId),
                inMemoryRepo(SkillRepository.class, skills, Skill::getId),
                inMemoryRepo(ResponsibilityRepository.class, responsibilities, Responsibility::getId),
                inMemoryRepo(EmployeeRepository.class, employees, Employee::getId),
                inMemoryRepo(EmployeeSkillRepository.class, empSkills, EmployeeSkill::getId),
                inMemoryRepo(EmployeeAvailabilityRepository.class, availability, EmployeeAvailability::getId),
                inMemoryRepo(ShiftRepository.class, shifts, Shift::getId),
                inMemoryRepo(ShiftResponsibilityRepository.class, shiftDuties, ShiftResponsibility::getId),
                inMemoryRepo(UserRepository.class, users, User::getId),
                inMemoryRepo(WorkloadLedgerRepository.class, ledger, WorkloadLedger::getId),
                new BCryptPasswordEncoder(4)
        );

        // First execution
        seeder.seed("TestDemoPass!2026");

        assertThat(settings).hasSize(1);
        RestaurantSettings s = settings.get(RestaurantSettings.SINGLETON_ID);
        assertThat(s.getRestaurantName()).isEqualTo("Harbour Hearth Bistro");
        assertThat(s.getTimezone()).isEqualTo("Asia/Kolkata");
        assertThat(s.getMinRestMinutes()).isEqualTo(600);
        assertThat(s.getMaxDailyMinutes()).isEqualTo(540);
        assertThat(s.getMaxWeeklyMinutes()).isEqualTo(2880);
        assertThat(s.getOvertimeThresholdWeeklyMinutes()).isEqualTo(2400);

        assertThat(skills).hasSize(7);
        assertThat(responsibilities).hasSize(8);
        assertThat(employees).hasSize(12);
        assertThat(employees.values().stream().filter(e -> e.getDepartment() == Department.KITCHEN).count()).isEqualTo(4);
        assertThat(employees.values().stream().filter(e -> e.getDepartment() == Department.FOH).count()).isEqualTo(5);
        assertThat(employees.values().stream().filter(e -> e.getDepartment() == Department.BAR).count()).isEqualTo(3);

        assertThat(users).hasSize(4);
        assertThat(users.values().stream().filter(u -> u.getRole() == Role.MANAGER).count()).isEqualTo(1);
        assertThat(users.values().stream().filter(u -> u.getRole() == Role.EMPLOYEE).count()).isEqualTo(3);

        assertThat(availability).hasSize(12 * 7 + 2); // 84 recurring opt-in + 2 Neha DATE_UNAVAILABLE
        assertThat(availability.values())
                .as("Seeder must not rely on LocalTime.MAX nanosecond precision")
                .noneMatch(a -> a.getEndTime().equals(java.time.LocalTime.MAX));
        assertThat(ledger).hasSize(2);
        assertThat(shifts.values()).allMatch(sh -> sh.getStatus() == ShiftStatus.SCHEDULED);
        assertThat(shiftDuties.values()).allMatch(d -> d.getCoverageStatus() == CoverageStatus.COVERED);

        // Capture snapshot of user password hashes before second run
        String mgrHashBefore = users.get(id("user:manager@harbourhearth.demo")).getPasswordHash();
        int shiftCountBefore = shifts.size();
        int availCountBefore = availability.size();

        // Second execution — MUST be strictly idempotent (zero duplicates, zero overwrites)
        seeder.seed("DifferentPasswordShouldNotOverwrite!2026");

        assertThat(settings).hasSize(1);
        assertThat(skills).hasSize(7);
        assertThat(responsibilities).hasSize(8);
        assertThat(employees).hasSize(12);
        assertThat(empSkills).hasSize(24);
        assertThat(availability).hasSize(availCountBefore);
        assertThat(shifts).hasSize(shiftCountBefore);
        assertThat(users).hasSize(4);
        assertThat(users.get(id("user:manager@harbourhearth.demo")).getPasswordHash()).isEqualTo(mgrHashBefore);
        assertThat(ledger).hasSize(2);

        // Verify baseline schedule has ZERO overlaps, <= 9h/day, >= 10h rest, <= 48h/week
        for (Employee emp : employees.values()) {
            List<Shift> empShifts = shifts.values().stream()
                    .filter(sh -> emp.getId().equals(sh.getAssignedEmployeeId()))
                    .sorted(Comparator.comparing(Shift::getStartAt))
                    .toList();
            long totalWeekMin = 0;
            Shift prev = null;
            for (Shift cur : empShifts) {
                long dur = Duration.between(cur.getStartAt(), cur.getEndAt()).toMinutes();
                assertThat(dur).isLessThanOrEqualTo(540);
                totalWeekMin += dur;
                if (prev != null) {
                    assertThat(cur.getStartAt()).isAfterOrEqualTo(prev.getEndAt());
                    long restMin = Duration.between(prev.getEndAt(), cur.getStartAt()).toMinutes();
                    assertThat(restMin).isGreaterThanOrEqualTo(600);
                }
                prev = cur;
            }
            assertThat(totalWeekMin).isLessThanOrEqualTo(2880);
        }

        // Scenario 1: Tue lunch direct cover
        Shift s1 = shifts.get(id("shift:S1-FOH-TUE"));
        assertThat(s1.getShiftDate()).isEqualTo(TUE);
        assertThat(s1.getAssignedEmployeeId()).isEqualTo(id("emp:EMP-F01"));

        // Scenario 2: Maya 38h + Fri 6h = 44h <= 48h cap (+240m OT), Rohan 30h, Neha 20h -> 26h (0 OT)
        long mayaBaselineMin = weeklyMinutes(shifts, id("emp:EMP-K02"));
        long rohanBaselineMin = weeklyMinutes(shifts, id("emp:EMP-B02"));
        long nehaBaselineMin = weeklyMinutes(shifts, id("emp:EMP-B03"));
        assertThat(mayaBaselineMin).isEqualTo(2280); // 38h
        assertThat(mayaBaselineMin + 360).isEqualTo(2640).isLessThanOrEqualTo(2880); // 44h <= 48h cap
        assertThat((mayaBaselineMin + 360) - 2400).isEqualTo(240); // +240m OT above 40h threshold
        assertThat(rohanBaselineMin).isEqualTo(1800); // 30h
        assertThat(nehaBaselineMin).isEqualTo(1200); // 20h
        assertThat(nehaBaselineMin + 360).isEqualTo(1560).isLessThanOrEqualTo(1800); // 26h <= 30h target (0 OT)

        // Scenario 3: Honest INFEASIBLE overnight Sat 19:00 IST -> Sun 01:00 IST
        Shift s3 = shifts.get(id("shift:S3-BAR-LEAD-SAT"));
        assertThat(s3.getShiftDate()).isEqualTo(SAT);
        assertThat(s3.getStartAt()).isEqualTo(Instant.parse("2026-12-26T13:30:00Z"));
        assertThat(s3.getEndAt()).isEqualTo(Instant.parse("2026-12-26T19:30:00Z"));

        AvailabilityEvaluator evaluator = new AvailabilityEvaluator();
        UUID alcoholCertId = id("skill:ALCOHOL_SERVICE_CERT");
        long eligibleAlternatives = employees.values().stream()
                .filter(e -> !e.getId().equals(s3.getAssignedEmployeeId()))
                .filter(e -> {
                    EmployeeSkill es = empSkills.get(new EmployeeSkill.EmployeeSkillId(e.getId(), alcoholCertId));
                    return es != null && es.isCertified() && (es.getExpiresAt() == null || !es.getExpiresAt().isBefore(SAT));
                })
                .filter(e -> {
                    List<EmployeeAvailability> empAvail = availability.values().stream()
                            .filter(a -> a.getEmployeeId().equals(e.getId()))
                            .toList();
                    return evaluator.isAvailableForShift(empAvail, s3.getStartAt(), s3.getEndAt(), IST);
                })
                .count();
        assertThat(eligibleAlternatives).isZero();

        // Also confirm Arjun (the assigned Bar Lead) IS opted-in & available for his own overnight shift
        List<EmployeeAvailability> arjunAvail = availability.values().stream()
                .filter(a -> a.getEmployeeId().equals(id("emp:EMP-B01")))
                .toList();
        assertThat(evaluator.isAvailableForShift(arjunAvail, s3.getStartAt(), s3.getEndAt(), IST)).isTrue();
    }

    private static long weeklyMinutes(Map<UUID, Shift> shifts, UUID employeeId) {
        return shifts.values().stream()
                .filter(sh -> employeeId.equals(sh.getAssignedEmployeeId()))
                .mapToLong(sh -> Duration.between(sh.getStartAt(), sh.getEndAt()).toMinutes())
                .sum();
    }
}
