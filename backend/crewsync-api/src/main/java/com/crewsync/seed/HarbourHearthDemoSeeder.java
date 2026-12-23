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
import com.crewsync.workforce.Skill;
import com.crewsync.workforce.SkillRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Idempotent demo data seeder for Harbour Hearth Bistro (Phase 3).
 * Uses deterministic UUIDs so repeated executions never duplicate or overwrite existing records.
 */
@Component
@Profile("demo")
public class HarbourHearthDemoSeeder {

    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    /** PostgreSQL TIME-safe end-of-day marker (avoids LocalTime.MAX nanosecond wraparound in JDBC). */
    public static final LocalTime END_OF_DAY = LocalTime.of(23, 59, 59);
    public static final LocalDate BASELINE_MONDAY = LocalDate.of(2026, 12, 21);
    public static final LocalDate TUE = BASELINE_MONDAY.plusDays(1); // 2026-12-22 — Scenario 1 (Clean Direct Cover)
    public static final LocalDate WED = BASELINE_MONDAY.plusDays(2); // 2026-12-23
    public static final LocalDate THU = BASELINE_MONDAY.plusDays(3); // 2026-12-24
    public static final LocalDate FRI = BASELINE_MONDAY.plusDays(4); // 2026-12-25 — Scenario 2 (2-Step Cascade)
    public static final LocalDate SAT = BASELINE_MONDAY.plusDays(5); // 2026-12-26 — Scenario 3 (Honest INFEASIBLE overnight)
    public static final LocalDate SUN = BASELINE_MONDAY.plusDays(6); // 2026-12-27

    private final RestaurantSettingsRepository settingsRepository;
    private final SkillRepository skillRepository;
    private final ResponsibilityRepository responsibilityRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeSkillRepository employeeSkillRepository;
    private final EmployeeAvailabilityRepository availabilityRepository;
    private final ShiftRepository shiftRepository;
    private final ShiftResponsibilityRepository shiftResponsibilityRepository;
    private final UserRepository userRepository;
    private final WorkloadLedgerRepository workloadLedgerRepository;
    private final PasswordEncoder passwordEncoder;

    public HarbourHearthDemoSeeder(RestaurantSettingsRepository settingsRepository,
                                   SkillRepository skillRepository,
                                   ResponsibilityRepository responsibilityRepository,
                                   EmployeeRepository employeeRepository,
                                   EmployeeSkillRepository employeeSkillRepository,
                                   EmployeeAvailabilityRepository availabilityRepository,
                                   ShiftRepository shiftRepository,
                                   ShiftResponsibilityRepository shiftResponsibilityRepository,
                                   UserRepository userRepository,
                                   WorkloadLedgerRepository workloadLedgerRepository,
                                   PasswordEncoder passwordEncoder) {
        this.settingsRepository = settingsRepository;
        this.skillRepository = skillRepository;
        this.responsibilityRepository = responsibilityRepository;
        this.employeeRepository = employeeRepository;
        this.employeeSkillRepository = employeeSkillRepository;
        this.availabilityRepository = availabilityRepository;
        this.shiftRepository = shiftRepository;
        this.shiftResponsibilityRepository = shiftResponsibilityRepository;
        this.userRepository = userRepository;
        this.workloadLedgerRepository = workloadLedgerRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public void seed(String rawDemoPassword) {
        Instant now = Instant.now();

        seedSettingsIfAbsent(now);
        seedSkillsAndResponsibilities();
        seedEmployeesAndSkills(now);
        seedAvailability();
        seedBaselineShifts(now);
        seedWorkloadLedger(now);
        seedDemoUsers(rawDemoPassword, now);
    }

    private void seedSettingsIfAbsent(Instant now) {
        if (settingsRepository.existsById(RestaurantSettings.SINGLETON_ID)) {
            return;
        }
        settingsRepository.save(new RestaurantSettings(
                RestaurantSettings.SINGLETON_ID,
                "Harbour Hearth Bistro",
                "Asia/Kolkata",
                600,   // 10h minimum rest (fictional demo rule)
                540,   // 9h daily max (fictional demo rule)
                2880,  // 48h weekly hard max (fictional demo rule)
                2400,  // 40h weekly soft OT threshold (fictional demo rule)
                14,    // 14-day fairness lookback
                (short) 2,
                120,   // 120-min consent timeout
                now
        ));
    }

    private void seedSkillsAndResponsibilities() {
        // 7 approved skills
        putSkill("GRILL", "Grill Station", false);
        putSkill("LINE_COOK", "Line Cooking", false);
        putSkill("FOOD_SAFETY_CERT", "Food Safety Certification", true);
        putSkill("SERVER", "Table Service", false);
        putSkill("POS_CASHIER", "POS & Closing Cash", false);
        putSkill("BARTENDER", "Bartending", false);
        putSkill("ALCOHOL_SERVICE_CERT", "Alcohol Service Certification", true);

        // 8 approved responsibilities
        putResp("GRILL_LEAD", "Grill Station Lead", Department.KITCHEN, Criticality.CRITICAL,
                id("skill:GRILL"), (short) 2, false, false);
        putResp("HOT_PASS_EXPO", "Hot Pass Expo", Department.KITCHEN, Criticality.HIGH,
                id("skill:LINE_COOK"), (short) 2, false, false);
        putResp("PREP_SUPPORT", "Prep Support", Department.KITCHEN, Criticality.LOW,
                id("skill:LINE_COOK"), (short) 1, false, true);
        putResp("FLOOR_SECTION_A", "Floor Section A", Department.FOH, Criticality.HIGH,
                id("skill:SERVER"), (short) 2, false, true);
        putResp("CASHIER_POS", "Cashier / Closing POS", Department.FOH, Criticality.HIGH,
                id("skill:POS_CASHIER"), (short) 2, false, false);
        putResp("TABLE_RUNNER", "Table Runner", Department.FOH, Criticality.STANDARD,
                id("skill:SERVER"), (short) 1, false, true);
        putResp("BAR_LEAD", "Bar Lead", Department.BAR, Criticality.CRITICAL,
                id("skill:ALCOHOL_SERVICE_CERT"), (short) 1, true, false);
        putResp("BAR_SUPPORT", "Bar Support", Department.BAR, Criticality.STANDARD,
                id("skill:BARTENDER"), (short) 1, false, false);
    }

    private void seedEmployeesAndSkills(Instant now) {
        // KITCHEN (4)
        putEmployee("EMP-K01", "Vikram Sharma", Department.KITCHEN, 2400, now);
        putEmpSkill("EMP-K01", "GRILL", (short) 3, false, null);
        putEmpSkill("EMP-K01", "LINE_COOK", (short) 3, false, null);
        putEmpSkill("EMP-K01", "FOOD_SAFETY_CERT", (short) 2, true, SAT.plusMonths(6));

        putEmployee("EMP-K02", "Maya Rao", Department.KITCHEN, 2400, now);
        putEmpSkill("EMP-K02", "GRILL", (short) 2, false, null);
        putEmpSkill("EMP-K02", "LINE_COOK", (short) 3, false, null);
        putEmpSkill("EMP-K02", "FOOD_SAFETY_CERT", (short) 2, true, SAT.plusMonths(6));

        putEmployee("EMP-K03", "Kabir Nair", Department.KITCHEN, 1800, now);
        putEmpSkill("EMP-K03", "LINE_COOK", (short) 2, false, null);

        putEmployee("EMP-K04", "Ananya Iyer", Department.KITCHEN, 1500, now);
        putEmpSkill("EMP-K04", "LINE_COOK", (short) 1, false, null);

        // FOH (5)
        putEmployee("EMP-F01", "Priya Menon", Department.FOH, 2400, now);
        putEmpSkill("EMP-F01", "SERVER", (short) 3, false, null);
        putEmpSkill("EMP-F01", "POS_CASHIER", (short) 2, false, null);

        putEmployee("EMP-F02", "Dev Kulkarni", Department.FOH, 1800, now);
        putEmpSkill("EMP-F02", "SERVER", (short) 2, false, null);
        putEmpSkill("EMP-F02", "POS_CASHIER", (short) 1, false, null);

        putEmployee("EMP-F03", "Tara Joshi", Department.FOH, 1800, now);
        putEmpSkill("EMP-F03", "SERVER", (short) 2, false, null);
        putEmpSkill("EMP-F03", "POS_CASHIER", (short) 2, false, null);

        putEmployee("EMP-F04", "Sana Khan", Department.FOH, 1500, now);
        putEmpSkill("EMP-F04", "SERVER", (short) 2, false, null);

        putEmployee("EMP-F05", "Imran Shaikh", Department.FOH, 2400, now);
        putEmpSkill("EMP-F05", "SERVER", (short) 3, false, null);
        putEmpSkill("EMP-F05", "POS_CASHIER", (short) 3, false, null);

        // BAR (3)
        putEmployee("EMP-B01", "Arjun Verma", Department.BAR, 2400, now);
        putEmpSkill("EMP-B01", "BARTENDER", (short) 3, false, null);
        putEmpSkill("EMP-B01", "ALCOHOL_SERVICE_CERT", (short) 3, true, SAT.plusMonths(6));

        // Rohan is cross-trained GRILL L2 (enables Scenario 2 cascade), and his alcohol cert is EXPIRED (Scenario 3!)
        putEmployee("EMP-B02", "Rohan Kapoor", Department.BAR, 2400, now);
        putEmpSkill("EMP-B02", "GRILL", (short) 2, false, null);
        putEmpSkill("EMP-B02", "BARTENDER", (short) 1, false, null);
        putEmpSkill("EMP-B02", "ALCOHOL_SERVICE_CERT", (short) 2, true, SAT.minusDays(6));

        // Neha holds valid alcohol cert (available Fri for Scenario 2, explicitly unavailable Sat night for Scenario 3!)
        putEmployee("EMP-B03", "Neha Patel", Department.BAR, 1800, now);
        putEmpSkill("EMP-B03", "BARTENDER", (short) 2, false, null);
        putEmpSkill("EMP-B03", "ALCOHOL_SERVICE_CERT", (short) 2, true, SAT.plusMonths(6));
    }

    private void seedAvailability() {
        // Explicit opt-in recurring availability (D-01) using PostgreSQL TIME-safe END_OF_DAY (23:59:59)
        String[] allStaff = {
                "EMP-K01", "EMP-K02", "EMP-K03", "EMP-K04",
                "EMP-F01", "EMP-F02", "EMP-F03", "EMP-F04", "EMP-F05",
                "EMP-B01", "EMP-B02", "EMP-B03"
        };
        for (String code : allStaff) {
            for (DayOfWeek dow : DayOfWeek.values()) {
                putRecurringAvail(code, dow, LocalTime.of(0, 0), END_OF_DAY, "Opt-in demo schedule window");
            }
        }
        // Scenario 3 override: Neha explicitly unavailable for Sat overnight Bar Lead shift (DATE_UNAVAILABLE beats RECURRING_AVAILABLE)
        putDateUnavailable("EMP-B03", SAT, LocalTime.of(0, 0), END_OF_DAY, "Family event — unavailable Saturday night");
        putDateUnavailable("EMP-B03", SUN, LocalTime.of(0, 0), LocalTime.of(6, 0), "Overnight unavailability spillover");
    }

    private void seedBaselineShifts(Instant now) {
        // Scenario 1 — Clean Direct Cover (Tue Lunch 11:00-16:00 IST, 5h, Priya on Floor Section A)
        putShift("S1-FOH-TUE", Department.FOH, TUE, ist(TUE, 11, 0), ist(TUE, 16, 0),
                "EMP-F01", false, "FLOOR_SECTION_A", now);
        // FOH supporting shifts (Dev/Tara/Sana/Imran all free Tue lunch with 0 overlap & >=10h rest)
        putShift("FOH-DEV-MON", Department.FOH, BASELINE_MONDAY, ist(BASELINE_MONDAY, 16, 0), ist(BASELINE_MONDAY, 21, 0),
                "EMP-F02", false, null, now);
        putShift("FOH-TARA-WED", Department.FOH, WED, ist(WED, 11, 0), ist(WED, 16, 0),
                "EMP-F03", false, null, now);
        putShift("FOH-TARA-THU", Department.FOH, THU, ist(THU, 17, 0), ist(THU, 22, 0),
                "EMP-F03", false, "CASHIER_POS", now);
        putShift("FOH-SANA-THU", Department.FOH, THU, ist(THU, 11, 0), ist(THU, 16, 0),
                "EMP-F04", false, "TABLE_RUNNER", now);
        putShift("FOH-IMRAN-MON", Department.FOH, BASELINE_MONDAY, ist(BASELINE_MONDAY, 11, 0), ist(BASELINE_MONDAY, 16, 0),
                "EMP-F05", false, null, now);

        // Scenario 2 — 2-Step Cascade Winner (Fri Dinner 17:00-23:00 IST, 6h peak)
        // Vikram on Grill Station Lead [CRITICAL]; Rohan on Bar Support [STANDARD] (same Fri 17-23 slot)
        putShift("S2-GRILL-FRI", Department.KITCHEN, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0),
                "EMP-K01", true, "GRILL_LEAD", now);
        putShift("S2-BAR-FRI", Department.BAR, FRI, ist(FRI, 17, 0), ist(FRI, 23, 0),
                "EMP-B02", true, "BAR_SUPPORT", now);

        // Maya baseline: 4x9h (Mon-Thu) + 2h (Sat 12-14) = 38h (2280m) -> Fri 6h pushes to 44h <= 48h cap (+240m OT!)
        putShift("K-MAYA-MON", Department.KITCHEN, BASELINE_MONDAY, ist(BASELINE_MONDAY, 9, 0), ist(BASELINE_MONDAY, 18, 0),
                "EMP-K02", false, null, now);
        putShift("K-MAYA-TUE", Department.KITCHEN, TUE, ist(TUE, 9, 0), ist(TUE, 18, 0),
                "EMP-K02", false, null, now);
        putShift("K-MAYA-WED", Department.KITCHEN, WED, ist(WED, 9, 0), ist(WED, 18, 0),
                "EMP-K02", false, null, now);
        putShift("K-MAYA-THU", Department.KITCHEN, THU, ist(THU, 9, 0), ist(THU, 18, 0),
                "EMP-K02", false, null, now);
        putShift("K-MAYA-SAT", Department.KITCHEN, SAT, ist(SAT, 12, 0), ist(SAT, 14, 0),
                "EMP-K02", false, null, now);

        // Rohan baseline: 3x8h (Mon-Wed) + Fri S2-BAR (6h) = 30h (1800m) -> 0 OT when moved to Grill!
        putShift("B-ROHAN-MON", Department.BAR, BASELINE_MONDAY, ist(BASELINE_MONDAY, 10, 0), ist(BASELINE_MONDAY, 18, 0),
                "EMP-B02", false, null, now);
        putShift("B-ROHAN-TUE", Department.BAR, TUE, ist(TUE, 10, 0), ist(TUE, 18, 0),
                "EMP-B02", false, null, now);
        putShift("B-ROHAN-WED", Department.BAR, WED, ist(WED, 10, 0), ist(WED, 18, 0),
                "EMP-B02", false, null, now);

        // Neha baseline: 4x5h (Mon-Thu) = 20h (1200m) -> Fri S2-BAR backfill (6h) brings her to 26h <= 30h target (0 OT!)
        putShift("B-NEHA-MON", Department.BAR, BASELINE_MONDAY, ist(BASELINE_MONDAY, 10, 0), ist(BASELINE_MONDAY, 15, 0),
                "EMP-B03", false, null, now);
        putShift("B-NEHA-TUE", Department.BAR, TUE, ist(TUE, 10, 0), ist(TUE, 15, 0),
                "EMP-B03", false, null, now);
        putShift("B-NEHA-WED", Department.BAR, WED, ist(WED, 10, 0), ist(WED, 15, 0),
                "EMP-B03", false, null, now);
        putShift("B-NEHA-THU", Department.BAR, THU, ist(THU, 10, 0), ist(THU, 15, 0),
                "EMP-B03", false, null, now);

        // Supporting kitchen shifts
        putShift("K-KABIR-WED", Department.KITCHEN, WED, ist(WED, 17, 0), ist(WED, 22, 0),
                "EMP-K03", false, "HOT_PASS_EXPO", now);
        putShift("K-ANANYA-THU", Department.KITCHEN, THU, ist(THU, 17, 0), ist(THU, 22, 0),
                "EMP-K04", false, "PREP_SUPPORT", now);

        // Scenario 3 — Honest INFEASIBLE (Overnight Sat 19:00 IST -> Sun 01:00 IST, 6h peak, Bar Lead cert required)
        putShift("S3-BAR-LEAD-SAT", Department.BAR, SAT, ist(SAT, 19, 0), ist(SUN, 1, 0),
                "EMP-B01", true, "BAR_LEAD", now);
    }

    private void seedWorkloadLedger(Instant now) {
        // Maya: +480m (8h) extra within 14-day fairness lookback (drives Scenario 2 fairness penalty)
        putLedger("ledger:MAYA-1", "EMP-K02", BASELINE_MONDAY.minusDays(8), "EXTRA_SHIFT", 480, now);
        // Imran: +360m (6h) extra within 14-day fairness lookback (ranks Dev/Tara/Sana above Imran in Scenario 1)
        putLedger("ledger:IMRAN-1", "EMP-F05", BASELINE_MONDAY.minusDays(6), "COMMITTED_RECOVERY", 360, now);
    }

    private void seedDemoUsers(String rawDemoPassword, Instant now) {
        putUser("manager@harbourhearth.demo", null, "Harbour Hearth Manager", Role.MANAGER, rawDemoPassword, now);
        putUser("rohan@harbourhearth.demo", id("emp:EMP-B02"), "Rohan Kapoor", Role.EMPLOYEE, rawDemoPassword, now);
        putUser("neha@harbourhearth.demo", id("emp:EMP-B03"), "Neha Patel", Role.EMPLOYEE, rawDemoPassword, now);
        putUser("maya@harbourhearth.demo", id("emp:EMP-K02"), "Maya Rao", Role.EMPLOYEE, rawDemoPassword, now);
    }

    private void putSkill(String code, String name, boolean isCert) {
        UUID skillId = id("skill:" + code);
        if (!skillRepository.existsById(skillId)) {
            skillRepository.save(new Skill(skillId, code, name, isCert));
        }
    }

    private void putResp(String code, String name, Department dept, Criticality crit,
                         UUID reqSkillId, short minProf, boolean reqCert, boolean canShare) {
        UUID respId = id("resp:" + code);
        if (!responsibilityRepository.existsById(respId)) {
            responsibilityRepository.save(new Responsibility(
                    respId, code, name, dept, crit, reqSkillId, minProf, reqCert, canShare
            ));
        }
    }

    private void putEmployee(String code, String name, Department dept, int targetMinutes, Instant now) {
        UUID empId = id("emp:" + code);
        if (!employeeRepository.existsById(empId)) {
            employeeRepository.save(new Employee(empId, code, name, dept, targetMinutes, null, true, now));
        }
    }

    private void putEmpSkill(String empCode, String skillCode, short prof, boolean cert, LocalDate expiresAt) {
        UUID empId = id("emp:" + empCode);
        UUID skillId = id("skill:" + skillCode);
        EmployeeSkill.EmployeeSkillId pk = new EmployeeSkill.EmployeeSkillId(empId, skillId);
        if (!employeeSkillRepository.existsById(pk)) {
            employeeSkillRepository.save(new EmployeeSkill(empId, skillId, prof, cert, expiresAt));
        }
    }

    private void putRecurringAvail(String empCode, DayOfWeek dow, LocalTime start, LocalTime end, String notes) {
        UUID winId = id("avail:rec:" + empCode + ":" + dow.getValue());
        if (!availabilityRepository.existsById(winId)) {
            availabilityRepository.save(new EmployeeAvailability(
                    winId, id("emp:" + empCode), AvailabilityType.RECURRING_AVAILABLE,
                    (short) dow.getValue(), null, start, end, notes
            ));
        }
    }

    private void putDateUnavailable(String empCode, LocalDate date, LocalTime start, LocalTime end, String notes) {
        UUID winId = id("avail:date:" + empCode + ":" + date);
        if (!availabilityRepository.existsById(winId)) {
            availabilityRepository.save(new EmployeeAvailability(
                    winId, id("emp:" + empCode), AvailabilityType.DATE_UNAVAILABLE,
                    null, date, start, end, notes
            ));
        }
    }

    private void putShift(String key, Department dept, LocalDate shiftDate, Instant startAt, Instant endAt,
                          String empCode, boolean isPeak, String respCode, Instant now) {
        UUID shiftId = id("shift:" + key);
        if (!shiftRepository.existsById(shiftId)) {
            shiftRepository.save(new Shift(
                    shiftId, dept, shiftDate, startAt, endAt, id("emp:" + empCode),
                    ShiftStatus.SCHEDULED, isPeak, now
            ));
        }
        if (respCode != null) {
            UUID srId = id("sr:" + key + ":" + respCode);
            if (!shiftResponsibilityRepository.existsById(srId)) {
                shiftResponsibilityRepository.save(new ShiftResponsibility(
                        srId, shiftId, id("resp:" + respCode), id("emp:" + empCode), CoverageStatus.COVERED
                ));
            }
        }
    }

    private void putLedger(String key, String empCode, LocalDate date, String sourceType, int minutesDelta, Instant now) {
        UUID ledgerId = id(key);
        if (!workloadLedgerRepository.existsById(ledgerId)) {
            workloadLedgerRepository.save(new WorkloadLedger(
                    ledgerId, id("emp:" + empCode), date, null, sourceType, minutesDelta, null, now
            ));
        }
    }

    private void putUser(String email, UUID employeeId, String fullName, Role role, String rawPassword, Instant now) {
        UUID userId = id("user:" + email);
        if (!userRepository.existsById(userId) && !userRepository.findByEmailIgnoreCase(email).isPresent()) {
            userRepository.save(new User(
                    userId, employeeId, email, passwordEncoder.encode(rawPassword), fullName, role, true, now
            ));
        }
    }

    public static Instant ist(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(IST).toInstant();
    }

    public static UUID id(String key) {
        return UUID.nameUUIDFromBytes(("crewsync:harbour-hearth:" + key).getBytes(StandardCharsets.UTF_8));
    }
}
