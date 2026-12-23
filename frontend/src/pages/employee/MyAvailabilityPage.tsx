import { CalendarClock, Plus, Trash2 } from 'lucide-react';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { workforceApi } from '../../api/services';
import { useAuth } from '../../auth/AuthContext';
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorBanner,
  InfoNote,
  LoadingBlock,
  PageHeader,
  SuccessBanner,
} from '../../components/ui';
import type { AvailabilityType, AvailabilityWindowResponse } from '../../types/api';
import { formatDayOfWeek, formatTimeSlice, humanizeCode } from '../../utils/format';

export function MyAvailabilityPage() {
  const { user } = useAuth();
  const employeeId = user?.employeeId;

  const [windows, setWindows] = useState<AvailabilityWindowResponse[]>([]);
  const [windowType, setWindowType] = useState<AvailabilityType>('DATE_UNAVAILABLE');
  const [dayOfWeek, setDayOfWeek] = useState(5);
  const [specificDate, setSpecificDate] = useState('2026-12-26');
  const [startTime, setStartTime] = useState('09:00');
  const [endTime, setEndTime] = useState('17:00');
  const [notes, setNotes] = useState('');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const loadWindows = useCallback(async () => {
    if (!employeeId) {
      setLoading(false);
      return;
    }
    setLoading(true);
    setError(null);
    try {
      setWindows(await workforceApi.listAvailability(employeeId));
    } catch (err) {
      setError(err);
    } finally {
      setLoading(false);
    }
  }, [employeeId]);

  useEffect(() => {
    loadWindows();
  }, [loadWindows]);

  const handleAdd = async (e: FormEvent) => {
    e.preventDefault();
    if (!employeeId) return;
    setError(null);
    setSuccess(null);
    if (endTime <= startTime) {
      setError(new Error('End time must be strictly after start time.'));
      return;
    }
    const isRecurring = windowType.startsWith('RECURRING');
    setSaving(true);
    try {
      await workforceApi.addAvailability(employeeId, {
        windowType,
        dayOfWeek: isRecurring ? dayOfWeek : null,
        specificDate: isRecurring ? null : specificDate,
        startTime: `${startTime}:00`,
        endTime: endTime === '23:59' ? '23:59:59.999999999' : `${endTime}:00`,
        notes: notes.trim() || null,
      });
      setNotes('');
      setSuccess('Availability window saved.');
      await loadWindows();
    } catch (err) {
      setError(err);
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async (windowId: string) => {
    if (!employeeId) return;
    setError(null);
    try {
      await workforceApi.deleteAvailability(employeeId, windowId);
      setWindows((prev) => prev.filter((w) => w.id !== windowId));
      setSuccess('Availability window removed.');
    } catch (err) {
      setError(err);
    }
  };

  if (!employeeId) {
    return (
      <EmptyState
        icon={<CalendarClock className="h-6 w-6" />}
        title="No linked employee profile"
        description="Your login account is not linked to an employee profile."
      />
    );
  }

  return (
    <div className="mx-auto max-w-2xl space-y-6">
      <PageHeader
        title="My Availability"
        subtitle="CrewSync uses strict opt-in availability — you are only eligible when explicitly marked available."
      />

      <InfoNote>
        <strong>Precedence:</strong>{' '}
        <code>
          DATE_UNAVAILABLE &gt; DATE_AVAILABLE &gt; RECURRING_UNAVAILABLE &gt;
          RECURRING_AVAILABLE &gt; NOT eligible
        </code>
      </InfoNote>

      <ErrorBanner error={error} onDismiss={() => setError(null)} />
      <SuccessBanner message={success} onDismiss={() => setSuccess(null)} />

      <Card className="p-5">
        <h2 className="mb-3 text-sm font-semibold text-slate-900">Add Availability Window</h2>
        <form onSubmit={handleAdd} className="grid gap-3 sm:grid-cols-2">
          <div>
            <label htmlFor="my-av-type" className="mb-1 block text-xs font-medium text-slate-700">
              Type
            </label>
            <select
              id="my-av-type"
              value={windowType}
              onChange={(e) => setWindowType(e.target.value as AvailabilityType)}
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="RECURRING_AVAILABLE">Recurring Available</option>
              <option value="RECURRING_UNAVAILABLE">Recurring Unavailable</option>
              <option value="DATE_AVAILABLE">Date Available</option>
              <option value="DATE_UNAVAILABLE">Date Unavailable</option>
            </select>
          </div>
          {windowType.startsWith('RECURRING') ? (
            <div>
              <label htmlFor="my-av-dow" className="mb-1 block text-xs font-medium text-slate-700">
                Day of Week
              </label>
              <select
                id="my-av-dow"
                value={dayOfWeek}
                onChange={(e) => setDayOfWeek(Number(e.target.value))}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              >
                {[1, 2, 3, 4, 5, 6, 7].map((d) => (
                  <option key={d} value={d}>
                    {formatDayOfWeek(d)}
                  </option>
                ))}
              </select>
            </div>
          ) : (
            <div>
              <label htmlFor="my-av-date" className="mb-1 block text-xs font-medium text-slate-700">
                Date
              </label>
              <input
                id="my-av-date"
                type="date"
                required
                value={specificDate}
                onChange={(e) => setSpecificDate(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
          )}
          <div>
            <label htmlFor="my-av-start" className="mb-1 block text-xs font-medium text-slate-700">
              Start (IST)
            </label>
            <input
              id="my-av-start"
              type="time"
              required
              value={startTime}
              onChange={(e) => setStartTime(e.target.value)}
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label htmlFor="my-av-end" className="mb-1 block text-xs font-medium text-slate-700">
              End (IST)
            </label>
            <input
              id="my-av-end"
              type="time"
              required
              value={endTime}
              onChange={(e) => setEndTime(e.target.value)}
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <div className="sm:col-span-2 flex flex-wrap items-end gap-2">
            <div className="flex-1 min-w-[180px]">
              <label htmlFor="my-av-notes" className="mb-1 block text-xs font-medium text-slate-700">
                Notes (optional)
              </label>
              <input
                id="my-av-notes"
                type="text"
                maxLength={200}
                value={notes}
                onChange={(e) => setNotes(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <Button type="submit" loading={saving}>
              <Plus className="h-4 w-4" />
              Save Window
            </Button>
          </div>
        </form>
      </Card>

      {loading ? (
        <LoadingBlock label="Loading availability" />
      ) : windows.length === 0 ? (
        <EmptyState
          icon={<CalendarClock className="h-6 w-6" />}
          title="No availability windows recorded"
          description="Under strict opt-in rules, you will not be suggested for extra recovery shifts until you declare available hours."
        />
      ) : (
        <Card className="divide-y divide-slate-100">
          {windows.map((w) => (
            <div key={w.id} className="flex items-center justify-between gap-3 px-4 py-3 text-sm">
              <div>
                <div className="flex flex-wrap items-center gap-2">
                  <Badge tone={w.windowType.endsWith('UNAVAILABLE') ? 'rose' : 'emerald'}>
                    {humanizeCode(w.windowType)}
                  </Badge>
                  <span className="font-medium text-slate-900">
                    {w.specificDate ?? formatDayOfWeek(w.dayOfWeek)} ·{' '}
                    {formatTimeSlice(w.startTime)}–{formatTimeSlice(w.endTime)}
                  </span>
                </div>
                {w.notes && <p className="mt-0.5 text-xs text-slate-500">{w.notes}</p>}
              </div>
              <button
                type="button"
                onClick={() => handleDelete(w.id)}
                aria-label="Delete availability window"
                className="rounded-lg p-1.5 text-slate-400 hover:bg-rose-50 hover:text-rose-600"
              >
                <Trash2 className="h-4 w-4" />
              </button>
            </div>
          ))}
        </Card>
      )}
    </div>
  );
}
