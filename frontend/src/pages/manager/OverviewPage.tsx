import { AlertTriangle, ArrowRight, CalendarDays, Scale, ShieldCheck, Users } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { absenceApi, recoveryApi, schedulingApi, settingsApi } from '../../api/services';
import { Badge, Button, Card, EmptyState, ErrorBanner, LoadingBlock, PageHeader, StatusBadge } from '../../components/ui';
import type { AbsenceResponse, FairnessSummaryResponse, SettingsResponse, ShiftResponse } from '../../types/api';
import { formatLocalTime, formatMinutes, formatShortDate } from '../../utils/format';

const DEMO_SCENARIOS = [
  {
    title: 'Direct Cover',
    subtitle: 'Tue 22 Dec · FOH · 3 fair direct options',
    to: '/absences/05035fed-3b2f-48a5-9c04-c569fa11f05c/recovery?runId=8a32df2e-e3ab-4ed8-b3d4-39420361c339',
  },
  {
    title: 'Two-Step Cascade',
    subtitle: 'Fri 25 Dec · Peak Grill Lead · Committed chain',
    to: '/absences/1ed47ebb-2d5f-41d2-931a-90eb217fd706/recovery?runId=96bed449-13a1-40bb-83a9-7a2c527d5c1b',
  },
  {
    title: 'Honest INFEASIBLE',
    subtitle: 'Sat 26 Dec · Overnight Bar Lead · Expired cert',
    to: '/absences/37bf61d4-1c5d-48a4-a5bd-93a984bb7467/recovery?runId=26ab3041-ae03-486a-82d7-7c5b23c13c09',
  },
];

export function OverviewPage() {
  const [absences, setAbsences] = useState<AbsenceResponse[]>([]);
  const [shifts, setShifts] = useState<ShiftResponse[]>([]);
  const [fairness, setFairness] = useState<FairnessSummaryResponse | null>(null);
  const [settings, setSettings] = useState<SettingsResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<unknown>(null);

  useEffect(() => {
    let active = true;
    (async () => {
      try {
        const [absData, shiftData, fairData, setData] = await Promise.all([
          absenceApi.list(),
          schedulingApi.listShifts({ from: '2026-12-21', to: '2026-12-27' }),
          recoveryApi.fairnessSummary(),
          settingsApi.get(),
        ]);
        if (!active) return;
        setAbsences(absData);
        setShifts(shiftData);
        setFairness(fairData);
        setSettings(setData);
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

  if (loading) return <LoadingBlock label="Loading operational overview" />;

  const activeAbsences = absences.filter((a) => a.status !== 'RESOLVED' && a.status !== 'CANCELLED');
  const disruptedShifts = shifts.filter((s) => s.status === 'DISRUPTED').length;
  const highestBurden = fairness
    ? [...fairness.employees].sort((a, b) => b.burdenIndex - a.burdenIndex).slice(0, 4)
    : [];

  return (
    <div>
      <PageHeader
        title="Operations Overview"
        subtitle="Live pre-shift disruption status and recovery readiness for Harbour Hearth Bistro."
        actions={
          <Link to="/absences">
            <Button>
              <AlertTriangle className="h-4 w-4" />
              Report / Manage Absences
            </Button>
          </Link>
        }
      />

      <ErrorBanner error={error} onDismiss={() => setError(null)} />

      {/* Live KPI Cards */}
      <div className="mb-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <Card className="p-5">
          <div className="flex items-center justify-between text-slate-500">
            <span className="text-xs font-medium uppercase tracking-wide">Active Absences</span>
            <AlertTriangle className="h-4 w-4 text-rose-600" />
          </div>
          <p className="mt-2 text-3xl font-semibold tabular-nums text-slate-900">
            {activeAbsences.length}
          </p>
          <p className="mt-1 text-xs text-slate-500">Awaiting recovery or consent</p>
        </Card>

        <Card className="p-5">
          <div className="flex items-center justify-between text-slate-500">
            <span className="text-xs font-medium uppercase tracking-wide">Disrupted Shifts</span>
            <CalendarDays className="h-4 w-4 text-amber-600" />
          </div>
          <p className="mt-2 text-3xl font-semibold tabular-nums text-slate-900">{disruptedShifts}</p>
          <p className="mt-1 text-xs text-slate-500">Of {shifts.length} shifts (21–27 Dec)</p>
        </Card>

        <Card className="p-5">
          <div className="flex items-center justify-between text-slate-500">
            <span className="text-xs font-medium uppercase tracking-wide">Active Team</span>
            <Users className="h-4 w-4 text-brand-600" />
          </div>
          <p className="mt-2 text-3xl font-semibold tabular-nums text-slate-900">
            {fairness?.employees.length ?? 0}
          </p>
          <p className="mt-1 text-xs text-slate-500">Across Kitchen, FOH &amp; Bar</p>
        </Card>

        <Card className="p-5">
          <div className="flex items-center justify-between text-slate-500">
            <span className="text-xs font-medium uppercase tracking-wide">Hard Weekly Cap</span>
            <ShieldCheck className="h-4 w-4 text-emerald-600" />
          </div>
          <p className="mt-2 text-3xl font-semibold tabular-nums text-slate-900">
            {settings ? formatMinutes(settings.maxWeeklyMinutes) : '—'}
          </p>
          <p className="mt-1 text-xs text-slate-500">
            {settings
              ? `${formatMinutes(settings.overtimeThresholdWeeklyMinutes)} OT · ${formatMinutes(settings.minRestMinutes)} rest`
              : 'Demo rules'}
          </p>
        </Card>
      </div>

      <div className="grid gap-6 lg:grid-cols-5">
        {/* Active Absences Queue */}
        <section className="lg:col-span-3">
          <div className="mb-3 flex items-center justify-between">
            <h2 className="text-base font-semibold text-slate-900">Open Recovery Queue</h2>
            <Link to="/absences" className="text-xs font-medium text-brand-700 hover:underline">
              View all ({absences.length})
            </Link>
          </div>
          {activeAbsences.length === 0 ? (
            <EmptyState
              icon={<ShieldCheck className="h-6 w-6 text-emerald-600" />}
              title="All scheduled shifts are covered"
              description="No open pre-shift absences require recovery right now. Use Schedule or Absences to report an unexpected absence."
              action={
                <Link to="/schedule">
                  <Button variant="secondary" size="sm">Open Schedule</Button>
                </Link>
              }
            />
          ) : (
            <Card className="divide-y divide-slate-100">
              {activeAbsences.map((abs) => (
                <div key={abs.id} className="flex flex-col gap-3 p-4 sm:flex-row sm:items-center sm:justify-between">
                  <div className="space-y-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-sm font-semibold text-slate-900">
                        {abs.employeeName ?? 'Employee'}
                      </span>
                      {abs.shiftDepartment && <Badge tone="neutral">{abs.shiftDepartment}</Badge>}
                      <StatusBadge status={abs.status} />
                    </div>
                    <p className="text-xs text-slate-600">
                      {abs.shiftDate ? formatShortDate(abs.shiftDate) : '—'}
                      {abs.shiftStartAt && abs.shiftEndAt
                        ? ` · ${formatLocalTime(abs.shiftStartAt, settings?.timezone)}–${formatLocalTime(abs.shiftEndAt, settings?.timezone)}`
                        : ''}
                      {abs.reasonNotes ? ` · ${abs.reasonNotes}` : ''}
                    </p>
                  </div>
                  <Link to={`/absences/${abs.id}/recovery`}>
                    <Button size="sm" variant="secondary">
                      Open Recovery
                      <ArrowRight className="h-3.5 w-3.5" />
                    </Button>
                  </Link>
                </div>
              ))}
            </Card>
          )}
        </section>

        {/* Fairness Snapshot */}
        <section className="lg:col-span-2">
          <div className="mb-3 flex items-center justify-between">
            <h2 className="flex items-center gap-1.5 text-base font-semibold text-slate-900">
              <Scale className="h-4 w-4 text-brand-600" />
              Highest Fairness Burden
            </h2>
            <Link to="/team" className="text-xs font-medium text-brand-700 hover:underline">
              Full roster
            </Link>
          </div>
          <Card className="divide-y divide-slate-100">
            {highestBurden.length === 0 ? (
              <p className="p-4 text-sm text-slate-500">No fairness records available.</p>
            ) : (
              highestBurden.map((emp) => {
                const pct = Math.min(100, Math.round((emp.burdenIndex / 1.5) * 100));
                return (
                  <div key={emp.employeeId} className="p-4">
                    <div className="flex items-center justify-between text-sm">
                      <span className="font-medium text-slate-900">{emp.fullName}</span>
                      <span className="tabular-nums font-semibold text-slate-800">
                        B = {emp.burdenIndex.toFixed(2)}
                      </span>
                    </div>
                    <div className="mt-1.5 h-1.5 w-full overflow-hidden rounded-full bg-slate-100">
                      <div
                        className={`h-full rounded-full ${
                          emp.burdenIndex > 1.15 ? 'bg-rose-500' : emp.burdenIndex > 0.7 ? 'bg-amber-500' : 'bg-brand-600'
                        }`}
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                    <p className="mt-1 text-xs tabular-nums text-slate-500">
                      Scheduled: {formatMinutes(emp.scheduledWeekMinutes)} / {formatMinutes(emp.targetWeeklyMinutes)}
                      {emp.recentExtraMinutes > 0
                        ? ` · Recent extra: +${formatMinutes(emp.recentExtraMinutes)}`
                        : ''}
                    </p>
                  </div>
                );
              })
            )}
          </Card>
          <div className="mt-4">
            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-500">
              Seeded Recovery Scenarios
            </h3>
            <Card className="divide-y divide-slate-100">
              {DEMO_SCENARIOS.map((scenario) => (
                <Link
                  key={scenario.to}
                  to={scenario.to}
                  className="flex items-center justify-between gap-3 px-4 py-3 text-xs transition-colors hover:bg-brand-50/60"
                >
                  <div>
                    <span className="block font-semibold text-slate-900">{scenario.title}</span>
                    <span className="block text-[11px] text-slate-500">{scenario.subtitle}</span>
                  </div>
                  <ArrowRight className="h-3.5 w-3.5 shrink-0 text-brand-700" />
                </Link>
              ))}
            </Card>
          </div>
        </section>
      </div>
    </div>
  );
}
