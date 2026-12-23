const DEFAULT_TZ = 'Asia/Kolkata';

const DAY_NAMES = ['', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];

export function formatMinutes(minutes: number): string {
  const sign = minutes < 0 ? '-' : '';
  const abs = Math.abs(minutes);
  const h = Math.floor(abs / 60);
  const m = abs % 60;
  if (h === 0) return `${sign}${m}m`;
  if (m === 0) return `${sign}${h}h`;
  return `${sign}${h}h ${m}m`;
}

export function formatSignedMinutes(minutes: number): string {
  if (minutes === 0) return '0 min';
  const sign = minutes > 0 ? '+' : '-';
  return `${sign}${formatMinutes(Math.abs(minutes))}`;
}

export function formatLocalTime(isoUtc: string, timeZone = DEFAULT_TZ): string {
  return new Intl.DateTimeFormat('en-IN', {
    timeZone,
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(new Date(isoUtc));
}

export function formatLocalDate(isoUtc: string, timeZone = DEFAULT_TZ): string {
  return new Intl.DateTimeFormat('en-CA', {
    timeZone,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(new Date(isoUtc));
}

export function formatShortDate(yyyyMmDd: string): string {
  const [y, m, d] = yyyyMmDd.split('-').map(Number);
  const date = new Date(Date.UTC(y, (m ?? 1) - 1, d ?? 1));
  return new Intl.DateTimeFormat('en-IN', {
    timeZone: 'UTC',
    weekday: 'short',
    day: 'numeric',
    month: 'short',
  }).format(date);
}

export function formatDateTime(isoUtc: string, timeZone = DEFAULT_TZ): string {
  return new Intl.DateTimeFormat('en-IN', {
    timeZone,
    day: 'numeric',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(new Date(isoUtc));
}

export function isOvernightShift(startAt: string, endAt: string, timeZone = DEFAULT_TZ): boolean {
  return formatLocalDate(startAt, timeZone) !== formatLocalDate(endAt, timeZone);
}

export function formatDayOfWeek(day: number | null): string {
  if (!day || day < 1 || day > 7) return '—';
  return DAY_NAMES[day];
}

export function formatTimeSlice(timeStr: string): string {
  if (timeStr.startsWith('23:59:59')) return '24:00';
  return timeStr.slice(0, 5);
}

/**
 * Converts a local date (YYYY-MM-DD) + HH:mm in Asia/Kolkata (+05:30) to UTC ISO string.
 * Asia/Kolkata has no DST. For other timezones, falls back to standard Date parsing.
 */
export function localToUtcIso(dateStr: string, timeStr: string, timeZone = DEFAULT_TZ): string {
  const normalizedTime = timeStr.length === 5 ? `${timeStr}:00` : timeStr;
  if (timeZone === 'Asia/Kolkata') {
    return new Date(`${dateStr}T${normalizedTime}+05:30`).toISOString();
  }
  return new Date(`${dateStr}T${normalizedTime}`).toISOString();
}

export function scoreTotal(breakdown: {
  overtimePenalty: number;
  perturbationPenalty: number;
  fairnessPenalty: number;
}): number {
  return breakdown.overtimePenalty + breakdown.perturbationPenalty + breakdown.fairnessPenalty;
}

export function humanizeCode(code: string): string {
  return code
    .replace(/_/g, ' ')
    .toLowerCase()
    .replace(/\b\w/g, (ch) => ch.toUpperCase());
}

export function isExpiredDate(dateStr: string | null, referenceDate = '2026-12-26'): boolean {
  if (!dateStr) return false;
  return dateStr < referenceDate;
}

export function shiftDurationMinutes(startAt: string, endAt: string): number {
  return Math.round((new Date(endAt).getTime() - new Date(startAt).getTime()) / 60000);
}
