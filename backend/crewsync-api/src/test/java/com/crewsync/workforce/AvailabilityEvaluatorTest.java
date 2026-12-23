package com.crewsync.workforce;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AvailabilityEvaluatorTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final UUID EMP = UUID.randomUUID();
    private static final LocalDate FRI = LocalDate.of(2026, 12, 25);
    private static final LocalDate SAT = LocalDate.of(2026, 12, 26);
    private static final LocalDate SUN = LocalDate.of(2026, 12, 27);

    private final AvailabilityEvaluator evaluator = new AvailabilityEvaluator();

    private Instant ist(LocalDate date, int hour, int min) {
        return date.atTime(hour, min).atZone(IST).toInstant();
    }

    private EmployeeAvailability recurring(AvailabilityType type, DayOfWeek dow, LocalTime start, LocalTime end) {
        return new EmployeeAvailability(UUID.randomUUID(), EMP, type, (short) dow.getValue(), null, start, end, null);
    }

    private EmployeeAvailability dateWin(AvailabilityType type, LocalDate date, LocalTime start, LocalTime end) {
        return new EmployeeAvailability(UUID.randomUUID(), EMP, type, null, date, start, end, null);
    }

    @Test
    void strictOptInRejectsMissingAvailability() {
        assertThat(evaluator.isAvailableForShift(List.of(), ist(FRI, 17, 0), ist(FRI, 23, 0), IST)).isFalse();
    }

    @Test
    void recurringAvailableMustCoverEntireShift() {
        List<EmployeeAvailability> windows = List.of(
                recurring(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, LocalTime.of(17, 0), LocalTime.of(22, 0))
        );
        assertThat(evaluator.isAvailableForShift(windows, ist(FRI, 17, 0), ist(FRI, 22, 0), IST)).isTrue();
        assertThat(evaluator.isAvailableForShift(windows, ist(FRI, 17, 0), ist(FRI, 23, 0), IST)).isFalse();
    }

    @Test
    void adjacentRecurringAvailableWindowsMergeToCoverShift() {
        List<EmployeeAvailability> windows = List.of(
                recurring(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, LocalTime.of(17, 0), LocalTime.of(20, 0)),
                recurring(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, LocalTime.of(20, 0), LocalTime.of(23, 0))
        );
        assertThat(evaluator.isAvailableForShift(windows, ist(FRI, 17, 0), ist(FRI, 23, 0), IST)).isTrue();
    }

    @Test
    void precedenceOrderDateUnavailBeatsDateAvailBeatsRecurringUnavailBeatsRecurringAvail() {
        EmployeeAvailability recAvail = recurring(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, LocalTime.of(9, 0), LocalTime.of(23, 0));
        EmployeeAvailability recUnavail = recurring(AvailabilityType.RECURRING_UNAVAILABLE, DayOfWeek.FRIDAY, LocalTime.of(17, 0), LocalTime.of(20, 0));
        EmployeeAvailability dateAvail = dateWin(AvailabilityType.DATE_AVAILABLE, FRI, LocalTime.of(17, 0), LocalTime.of(23, 0));
        EmployeeAvailability dateUnavail = dateWin(AvailabilityType.DATE_UNAVAILABLE, FRI, LocalTime.of(18, 0), LocalTime.of(19, 0));

        // RECURRING_UNAVAILABLE blocks RECURRING_AVAILABLE
        assertThat(evaluator.isAvailableForShift(List.of(recAvail, recUnavail), ist(FRI, 17, 0), ist(FRI, 23, 0), IST)).isFalse();

        // DATE_AVAILABLE overrides RECURRING_UNAVAILABLE
        assertThat(evaluator.isAvailableForShift(List.of(recAvail, recUnavail, dateAvail), ist(FRI, 17, 0), ist(FRI, 23, 0), IST)).isTrue();

        // DATE_UNAVAILABLE overrides DATE_AVAILABLE
        assertThat(evaluator.isAvailableForShift(List.of(recAvail, recUnavail, dateAvail, dateUnavail), ist(FRI, 17, 0), ist(FRI, 23, 0), IST)).isFalse();
    }

    @Test
    void overnightShiftSplitsAtAsiaKolkataMidnightAndUsesLocalTimeMax() {
        // Sat 19:00 IST -> Sun 01:00 IST is Sat 13:30Z -> Sat 19:30Z in UTC (same UTC date, overnight in IST!)
        Instant startUtc = Instant.parse("2026-12-26T13:30:00Z");
        Instant endUtc = Instant.parse("2026-12-26T19:30:00Z");

        List<AvailabilityEvaluator.LocalSegment> segments = evaluator.splitIntoLocalSegments(startUtc, endUtc, IST);
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0)).isEqualTo(new AvailabilityEvaluator.LocalSegment(SAT, LocalTime.of(19, 0), LocalTime.MAX));
        assertThat(segments.get(1)).isEqualTo(new AvailabilityEvaluator.LocalSegment(SUN, LocalTime.of(0, 0), LocalTime.of(1, 0)));

        // Both days opted in with LocalTime.MAX on Saturday -> true
        List<EmployeeAvailability> bothDays = List.of(
                recurring(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.SATURDAY, LocalTime.of(18, 0), LocalTime.MAX),
                recurring(AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.SUNDAY, LocalTime.of(0, 0), LocalTime.of(2, 0))
        );
        assertThat(evaluator.isAvailableForShift(bothDays, startUtc, endUtc, IST)).isTrue();

        // Missing Sunday early-morning opt-in -> false
        assertThat(evaluator.isAvailableForShift(List.of(bothDays.get(0)), startUtc, endUtc, IST)).isFalse();

        // DATE_UNAVAILABLE on Sunday 00:00-01:00 blocks the overnight shift -> false
        List<EmployeeAvailability> blockedSun = List.of(
                bothDays.get(0),
                bothDays.get(1),
                dateWin(AvailabilityType.DATE_UNAVAILABLE, SUN, LocalTime.of(0, 0), LocalTime.of(1, 0))
        );
        assertThat(evaluator.isAvailableForShift(blockedSun, startUtc, endUtc, IST)).isFalse();
    }

    @Test
    void endOfDayPrecisionVariantsCoverMidnightAcrossNonUtcJvmTimezones() {
        Instant startUtc = Instant.parse("2026-12-26T13:30:00Z"); // Sat 19:00 IST
        Instant endUtc = Instant.parse("2026-12-26T19:30:00Z");   // Sun 01:00 IST
        EmployeeAvailability sunEarly = recurring(
                AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.SUNDAY, LocalTime.of(0, 0), LocalTime.of(2, 0));

        List<LocalTime> endOfDayVariants = List.of(
                LocalTime.of(23, 59, 59),              // PostgreSQL whole-second / seeder representation
                LocalTime.of(23, 59, 59, 999_000_000), // JDBC millisecond precision
                LocalTime.of(23, 59, 59, 999_999_000), // PostgreSQL TIME microsecond precision
                LocalTime.MAX                          // Java nanosecond max
        );

        java.util.TimeZone previous = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
            for (LocalTime eod : endOfDayVariants) {
                EmployeeAvailability satFull = recurring(
                        AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.SATURDAY, LocalTime.of(0, 0), eod);
                assertThat(evaluator.isAvailableForShift(List.of(satFull, sunEarly), startUtc, endUtc, IST))
                        .as("End-of-day precision variant %s must cover midnight", eod)
                        .isTrue();
            }

            // 23:59:00 explicitly stops one minute before midnight and must NOT cover the overnight segment
            EmployeeAvailability satStopsEarly = recurring(
                    AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.SATURDAY, LocalTime.of(0, 0), LocalTime.of(23, 59, 0));
            assertThat(evaluator.isAvailableForShift(List.of(satStopsEarly, sunEarly), startUtc, endUtc, IST))
                    .isFalse();

            // Ordinary daytime window unaffected under non-UTC JVM default timezone
            EmployeeAvailability daytime = recurring(
                    AvailabilityType.RECURRING_AVAILABLE, DayOfWeek.FRIDAY, LocalTime.of(9, 0), LocalTime.of(17, 0));
            assertThat(evaluator.isAvailableForShift(List.of(daytime), ist(FRI, 9, 0), ist(FRI, 17, 0), IST)).isTrue();
            assertThat(evaluator.isAvailableForShift(List.of(daytime), ist(FRI, 9, 0), ist(FRI, 17, 1), IST)).isFalse();
        } finally {
            java.util.TimeZone.setDefault(previous);
        }
    }
}
