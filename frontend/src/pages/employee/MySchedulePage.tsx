import { CalendarDays, Moon, Scale } from 'lucide-react';
import { useEffect, useState } from 'react';
import { recoveryApi, schedulingApi } from '../../api/services';
import {
  Badge,
  Card,
  EmptyState,
  ErrorBanner,
  LoadingBlock,
  PageHeader,
  StatusBadge,
} from '../../components/ui';
import type { FairnessSummaryResponse, ShiftResponse } from '../../types/api';
import {
  formatLocalTime,
  formatMinutes,
  formatShortDate,
  isOvernightShift,
  shiftDurationMinutes,
} from '../../utils/format';

export function MySchedulePage() {
  const [shifts, setShifts] = useState<ShiftResponse[]>([]);
  const [fairness, setFairness] = useState<FairnessSummaryResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<unknown>(null);

  useEffect(() => {
    let active = true;
    (async () => {
      try {
        const [shiftData, fairData] = await Promise.all([
          schedulingApi.listShifts({ from: '2026-12-21', to: '2026-12-27', mine: true }),
          recoveryApi.fairnessSummary(),
        ]);
        if (!active) return;
        setShifts(shiftData);
        setFairness(fairData);
      } catch (err) {
        if (active) setError(err);
      } finally {
        if (active) setLoading(false);
      }
    })();
    return () => {
      active = false;
    };
  }, []);

  const selfFairness = fairness?.employees[0];

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <PageHeader
        title="My Schedule"
        subtitle="Your assigned shifts and responsibilities (displayed in Asia/Kolkata)."
      />

      <ErrorBanner error={error} onDismiss={() => setError(null)} />

      {loading ? (
        <LoadingBlock label="Loading your schedule" />
      ) : (
        <>
          {selfFairness && (
            <Card className="grid grid-cols-3 gap-4 p-4 text-center">
              <div>
                <p className="text-xs text-slate-500">Scheduled</p>
                <p className="mt-1 text-lg font-semibold tabular-nums text-slate-900">
                  {formatMinutes(selfFairness.scheduledWeekMinutes)}
                </p>
              </div>
              <div>
                <p className="text-xs text-slate-500">Target</p>
                <p className="mt-1 text-lg font-semibold tabular-nums text-slate-900">
                  {formatMinutes(selfFairness.targetWeeklyMinutes)}
                </p>
              </div>
              <div>
                <p className="flex items-center justify-center gap-1 text-xs text-slate-500">
                  <Scale className="h-3 w-3 text-brand-600" />
                  Burden B(e)
                </p>
                <p className="mt-1 text-lg font-semibold tabular-nums text-brand-800">
                  {selfFairness.burdenIndex.toFixed(2)}
                </p>
              </div>
            </Card>
          )}

          {shifts.length === 0 ? (
            <EmptyState
              icon={<CalendarDays className="h-6 w-6" />}
              title="No shifts scheduled"
              description="You have no assigned shifts in the 21–27 Dec window."
            />
          ) : (
            <div className="space-y-3">
              {shifts.map((shift) => (
                <Card key={shift.id} className="p-4">
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div>
                      <p className="text-sm font-semibold text-slate-900">
                        {formatShortDate(shift.shiftDate)}
                      </p>
                      <p className="mt-0.5 flex flex-wrap items-center gap-2 text-xs tabular-nums text-slate-600">
                        <span>
                          {formatLocalTime(shift.startAt)}–{formatLocalTime(shift.endAt)} IST (
                          {formatMinutes(shiftDurationMinutes(shift.startAt, shift.endAt))})
                        </span>
                        {isOvernightShift(shift.startAt, shift.endAt) && (
                          <Badge tone="indigo">
                            <Moon className="h-3 w-3" />
                            Overnight
                          </Badge>
                        )}
                      </p>
                    </div>
                    <div className="flex items-center gap-2">
                      <Badge tone="neutral">{shift.department}</Badge>
                      <StatusBadge status={shift.status} />
                    </div>
                  </div>
                  {shift.responsibilities.length > 0 && (
                    <div className="mt-3 flex flex-wrap gap-1.5">
                      {shift.responsibilities.map((r) => (
                        <Badge key={r.id} tone="teal">
                          {r.responsibilityName}
                        </Badge>
                      ))}
                    </div>
                  )}
                </Card>
              ))}
            </div>
          )}
        </>
      )}
    </div>
  );
}
