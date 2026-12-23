package com.crewsync.workforce;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Evaluates strict opt-in availability (D-01) with exact precedence:
 * DATE_UNAVAILABLE > DATE_AVAILABLE > RECURRING_UNAVAILABLE > RECURRING_AVAILABLE > NOT eligible.
 * Splits overnight shifts at local midnight in the configured restaurant timezone (e.g. Asia/Kolkata).
 */
@Component
public class AvailabilityEvaluator {

    public record LocalSegment(LocalDate date, LocalTime start, LocalTime end) {}
    private record MinuteRange(int start, int end) {}

    public boolean isAvailableForShift(List<EmployeeAvailability> windows,
                                       Instant shiftStartUtc,
                                       Instant shiftEndUtc,
                                       ZoneId zoneId) {
        if (windows == null || windows.isEmpty() || !shiftEndUtc.isAfter(shiftStartUtc)) {
            return false;
        }
        List<LocalSegment> segments = splitIntoLocalSegments(shiftStartUtc, shiftEndUtc, zoneId);
        for (LocalSegment segment : segments) {
            if (!isSegmentAvailable(windows, segment)) {
                return false;
            }
        }
        return true;
    }

    public List<LocalSegment> splitIntoLocalSegments(Instant startAt, Instant endAt, ZoneId zoneId) {
        List<LocalSegment> segments = new ArrayList<>();
        ZonedDateTime cursor = startAt.atZone(zoneId);
        ZonedDateTime end = endAt.atZone(zoneId);
        while (cursor.toInstant().isBefore(end.toInstant())) {
            LocalDate date = cursor.toLocalDate();
            ZonedDateTime nextMidnight = date.plusDays(1).atStartOfDay(zoneId);
            ZonedDateTime segEnd = end.toInstant().isBefore(nextMidnight.toInstant()) ? end : nextMidnight;
            LocalTime localEnd = segEnd.toLocalDate().equals(date) ? segEnd.toLocalTime() : LocalTime.MAX;
            segments.add(new LocalSegment(date, cursor.toLocalTime(), localEnd));
            cursor = segEnd;
        }
        return segments;
    }

    private boolean isSegmentAvailable(List<EmployeeAvailability> windows, LocalSegment segment) {
        int segStart = toStartMinuteOfDay(segment.start());
        int segEnd = toEndMinuteOfDay(segment.end());
        if (segEnd <= segStart) {
            return false;
        }
        MinuteRange fullSeg = new MinuteRange(segStart, segEnd);

        // 1. DATE_UNAVAILABLE beats everything
        List<MinuteRange> dateUnavail = collectRanges(windows, segment.date(), AvailabilityType.DATE_UNAVAILABLE);
        if (anyOverlaps(dateUnavail, fullSeg)) {
            return false;
        }

        // 2. DATE_AVAILABLE overrides RECURRING_UNAVAILABLE and RECURRING_AVAILABLE
        List<MinuteRange> dateAvail = mergeRanges(collectRanges(windows, segment.date(), AvailabilityType.DATE_AVAILABLE));
        List<MinuteRange> remaining = subtractRanges(fullSeg, dateAvail);
        if (remaining.isEmpty()) {
            return true;
        }

        // 3. RECURRING_UNAVAILABLE blocks remaining portions not covered by DATE_AVAILABLE
        List<MinuteRange> recUnavail = collectRanges(windows, segment.date(), AvailabilityType.RECURRING_UNAVAILABLE);
        // 4. RECURRING_AVAILABLE must fully cover any remaining portion (strict opt-in: no window => NOT eligible)
        List<MinuteRange> recAvail = mergeRanges(collectRanges(windows, segment.date(), AvailabilityType.RECURRING_AVAILABLE));

        for (MinuteRange gap : remaining) {
            if (anyOverlaps(recUnavail, gap)) {
                return false;
            }
            if (!isFullyCovered(gap, recAvail)) {
                return false;
            }
        }
        return true;
    }

    private static int toStartMinuteOfDay(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }

    private static int toEndMinuteOfDay(LocalTime time) {
        return isEndOfDay(time) ? 1440 : time.getHour() * 60 + time.getMinute();
    }

    /** Treats 23:59:59 at any sub-second precision (including LocalTime.MAX) as midnight (minute 1440). */
    private static boolean isEndOfDay(LocalTime time) {
        return time.getHour() == 23 && time.getMinute() == 59 && time.getSecond() == 59;
    }

    private static List<MinuteRange> collectRanges(List<EmployeeAvailability> windows,
                                                   LocalDate date,
                                                   AvailabilityType type) {
        List<MinuteRange> ranges = new ArrayList<>();
        short isoDow = (short) date.getDayOfWeek().getValue();
        for (EmployeeAvailability w : windows) {
            if (w.getWindowType() != type) {
                continue;
            }
            boolean matches = switch (type) {
                case DATE_AVAILABLE, DATE_UNAVAILABLE -> date.equals(w.getSpecificDate());
                case RECURRING_AVAILABLE, RECURRING_UNAVAILABLE -> w.getDayOfWeek() != null && w.getDayOfWeek() == isoDow;
            };
            if (matches) {
                ranges.add(new MinuteRange(toStartMinuteOfDay(w.getStartTime()), toEndMinuteOfDay(w.getEndTime())));
            }
        }
        return ranges;
    }

    private static boolean anyOverlaps(List<MinuteRange> ranges, MinuteRange target) {
        for (MinuteRange r : ranges) {
            if (r.start() < target.end() && target.start() < r.end()) {
                return true;
            }
        }
        return false;
    }

    private static List<MinuteRange> mergeRanges(List<MinuteRange> ranges) {
        if (ranges.size() <= 1) {
            return ranges;
        }
        List<MinuteRange> sorted = new ArrayList<>(ranges);
        sorted.sort(Comparator.comparingInt(MinuteRange::start).thenComparingInt(MinuteRange::end));
        List<MinuteRange> merged = new ArrayList<>();
        MinuteRange cur = sorted.get(0);
        for (int i = 1; i < sorted.size(); i++) {
            MinuteRange next = sorted.get(i);
            if (next.start() <= cur.end()) {
                cur = new MinuteRange(cur.start(), Math.max(cur.end(), next.end()));
            } else {
                merged.add(cur);
                cur = next;
            }
        }
        merged.add(cur);
        return merged;
    }

    private static List<MinuteRange> subtractRanges(MinuteRange full, List<MinuteRange> mergedCovers) {
        List<MinuteRange> remainder = new ArrayList<>();
        int cursor = full.start();
        for (MinuteRange cover : mergedCovers) {
            if (cover.end() <= cursor) {
                continue;
            }
            if (cover.start() >= full.end()) {
                break;
            }
            if (cover.start() > cursor) {
                remainder.add(new MinuteRange(cursor, cover.start()));
            }
            cursor = Math.max(cursor, cover.end());
            if (cursor >= full.end()) {
                return remainder;
            }
        }
        if (cursor < full.end()) {
            remainder.add(new MinuteRange(cursor, full.end()));
        }
        return remainder;
    }

    private static boolean isFullyCovered(MinuteRange gap, List<MinuteRange> mergedCovers) {
        return subtractRanges(gap, mergedCovers).isEmpty();
    }
}
