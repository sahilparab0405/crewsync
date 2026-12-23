import { CalendarClock, Plus, Scale, ShieldCheck, Trash2, Users } from 'lucide-react';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { recoveryApi, workforceApi } from '../../api/services';
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorBanner,
  InfoNote,
  LoadingBlock,
  Modal,
  PageHeader,
  SuccessBanner,
} from '../../components/ui';
import type {
  AvailabilityType,
  AvailabilityWindowResponse,
  Department,
  EmployeeResponse,
  FairnessSummaryResponse,
  SkillResponse,
} from '../../types/api';
import {
  formatDayOfWeek,
  formatMinutes,
  formatTimeSlice,
  humanizeCode,
  isExpiredDate,
} from '../../utils/format';

export function TeamPage() {
  const [employees, setEmployees] = useState<EmployeeResponse[]>([]);
  const [skills, setSkills] = useState<SkillResponse[]>([]);
  const [fairness, setFairness] = useState<FairnessSummaryResponse | null>(null);
  const [deptFilter, setDeptFilter] = useState<Department | ''>('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<unknown>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [availTarget, setAvailTarget] = useState<EmployeeResponse | null>(null);
  const [windows, setWindows] = useState<AvailabilityWindowResponse[]>([]);
  const [availLoading, setAvailLoading] = useState(false);
  const [windowType, setWindowType] = useState<AvailabilityType>('DATE_UNAVAILABLE');
  const [dayOfWeek, setDayOfWeek] = useState(5);
  const [specificDate, setSpecificDate] = useState('2026-12-26');
  const [startTime, setStartTime] = useState('00:00');
  const [endTime, setEndTime] = useState('23:59');
  const [notes, setNotes] = useState('');
  const [savingAvail, setSavingAvail] = useState(false);
  const [modalError, setModalError] = useState<unknown>(null);

  const [skillTarget, setSkillTarget] = useState<EmployeeResponse | null>(null);
  const [selectedSkillId, setSelectedSkillId] = useState('');
  const [proficiency, setProficiency] = useState(2);
  const [certified, setCertified] = useState(false);
  const [expiresAt, setExpiresAt] = useState('');
  const [savingSkill, setSavingSkill] = useState(false);

  const loadData = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [empData, skillData, fairData] = await Promise.all([
        workforceApi.listEmployees(deptFilter ? { department: deptFilter } : undefined),
        workforceApi.listSkills(),
        recoveryApi.fairnessSummary(),
      ]);
      setEmployees(empData);
      setSkills(skillData);
      setFairness(fairData);
    } catch (err) {
      setError(err);
    } finally {
      setLoading(false);
    }
  }, [deptFilter]);

  useEffect(() => {
    loadData();
  }, [loadData]);

  const fairnessByEmp = new Map(fairness?.employees.map((f) => [f.employeeId, f]) ?? []);

  const openAvailabilityModal = async (emp: EmployeeResponse) => {
    setAvailTarget(emp);
    setModalError(null);
    setAvailLoading(true);
    try {
      setWindows(await workforceApi.listAvailability(emp.id));
    } catch (err) {
      setModalError(err);
    } finally {
      setAvailLoading(false);
    }
  };

  const handleAddAvailability = async (e: FormEvent) => {
    e.preventDefault();
    if (!availTarget) return;
    setModalError(null);
    if (endTime <= startTime) {
      setModalError(new Error('End time must be strictly after start time.'));
      return;
    }
    const isRecurring = windowType.startsWith('RECURRING');
    setSavingAvail(true);
    try {
      await workforceApi.addAvailability(availTarget.id, {
        windowType,
        dayOfWeek: isRecurring ? dayOfWeek : null,
        specificDate: isRecurring ? null : specificDate,
        startTime: startTime.length === 5 ? `${startTime}:00` : startTime,
        endTime: endTime === '23:59' ? '23:59:59.999999999' : `${endTime}:00`,
        notes: notes.trim() || null,
      });
      setNotes('');
      setWindows(await workforceApi.listAvailability(availTarget.id));
      setSuccess(`Availability updated for ${availTarget.fullName}.`);
    } catch (err) {
      setModalError(err);
    } finally {
      setSavingAvail(false);
    }
  };

  const handleDeleteWindow = async (winId: string) => {
    if (!availTarget) return;
    setModalError(null);
    try {
      await workforceApi.deleteAvailability(availTarget.id, winId);
      setWindows((prev) => prev.filter((w) => w.id !== winId));
    } catch (err) {
      setModalError(err);
    }
  };

  const handleUpsertSkill = async (e: FormEvent) => {
    e.preventDefault();
    if (!skillTarget || !selectedSkillId) return;
    setSavingSkill(true);
    setModalError(null);
    try {
      const skillMeta = skills.find((s) => s.id === selectedSkillId);
      await workforceApi.upsertSkills(skillTarget.id, [
        {
          skillId: selectedSkillId,
          proficiencyLevel: proficiency,
          certified: Boolean(skillMeta?.isCertification && certified),
          expiresAt: skillMeta?.isCertification && expiresAt ? expiresAt : null,
        },
      ]);
      setSkillTarget(null);
      setSuccess(`Skills updated for ${skillTarget.fullName}.`);
      await loadData();
    } catch (err) {
      setModalError(err);
    } finally {
      setSavingSkill(false);
    }
  };

  const selectedSkillMeta = skills.find((s) => s.id === selectedSkillId);

  return (
    <div className="space-y-6">
      <PageHeader
        title="Team, Skills & Fairness"
        subtitle="Inspect staff qualifications, certification expiries, opt-in availability, and 14-day fairness burden."
        actions={
          <select
            aria-label="Filter by department"
            value={deptFilter}
            onChange={(e) => setDeptFilter(e.target.value as Department | '')}
            className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm"
          >
            <option value="">All Departments</option>
            <option value="KITCHEN">Kitchen</option>
            <option value="FOH">FOH</option>
            <option value="BAR">Bar</option>
          </select>
        }
      />

      <ErrorBanner error={error} onDismiss={() => setError(null)} />
      <SuccessBanner message={success} onDismiss={() => setSuccess(null)} />

      {loading ? (
        <LoadingBlock label="Loading team roster" />
      ) : employees.length === 0 ? (
        <EmptyState
          icon={<Users className="h-6 w-6" />}
          title="No employees found"
          description="No employees match the selected department filter."
        />
      ) : (
        <Card className="overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full min-w-[820px] text-left text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-600">
                <tr>
                  <th className="px-4 py-3">Employee</th>
                  <th className="px-4 py-3">Dept</th>
                  <th className="px-4 py-3">Skills &amp; Certifications</th>
                  <th className="px-4 py-3">Weekly Load</th>
                  <th className="px-4 py-3">Fairness B(e)</th>
                  <th className="px-4 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {employees.map((emp) => {
                  const f = fairnessByEmp.get(emp.id);
                  return (
                    <tr key={emp.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3">
                        <p className="font-medium text-slate-900">{emp.fullName}</p>
                        <p className="text-xs text-slate-500">{emp.employeeCode}</p>
                      </td>
                      <td className="px-4 py-3">
                        <Badge tone="neutral">{emp.department}</Badge>
                      </td>
                      <td className="px-4 py-3">
                        <div className="flex flex-wrap gap-1">
                          {emp.skills.map((sk) => {
                            const expired = sk.isCertification && isExpiredDate(sk.expiresAt);
                            return (
                              <Badge
                                key={sk.skillId}
                                tone={expired ? 'rose' : sk.isCertification ? 'teal' : 'neutral'}
                              >
                                {sk.isCertification && <ShieldCheck className="h-3 w-3" />}
                                {sk.skillCode} L{sk.proficiencyLevel}
                                {expired ? ' (EXPIRED)' : ''}
                              </Badge>
                            );
                          })}
                        </div>
                      </td>
                      <td className="px-4 py-3 text-xs tabular-nums">
                        <p className="font-medium text-slate-800">
                          {formatMinutes(f?.scheduledWeekMinutes ?? 0)} /{' '}
                          {formatMinutes(emp.targetWeeklyMinutes)}
                        </p>
                        {f && f.recentExtraMinutes > 0 && (
                          <p className="text-amber-700">
                            +{formatMinutes(f.recentExtraMinutes)} ledger ({fairness?.lookbackDays}d)
                          </p>
                        )}
                      </td>
                      <td className="px-4 py-3">
                        <span className="inline-flex items-center gap-1 rounded bg-slate-100 px-2 py-0.5 text-xs font-semibold tabular-nums text-slate-800">
                          <Scale className="h-3 w-3 text-brand-600" />
                          {f ? f.burdenIndex.toFixed(2) : '—'}
                        </span>
                      </td>
                      <td className="px-4 py-3 text-right">
                        <div className="inline-flex items-center gap-1">
                          <Button
                            size="sm"
                            variant="ghost"
                            onClick={() => {
                              setModalError(null);
                              setSkillTarget(emp);
                              setSelectedSkillId(skills[0]?.id ?? '');
                              setProficiency(2);
                              setCertified(false);
                              setExpiresAt('');
                            }}
                          >
                            Skills
                          </Button>
                          <Button
                            size="sm"
                            variant="secondary"
                            onClick={() => openAvailabilityModal(emp)}
                          >
                            <CalendarClock className="h-3.5 w-3.5" />
                            Availability
                          </Button>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </Card>
      )}

      <InfoNote>
        <strong>Fairness formula separation:</strong> Scheduled weekly hours (from active shifts in
        the current ISO week) and recent extra minutes (from strictly prior{' '}
        <code>workload_ledger</code> rows) are weighted separately (0.60 / 0.40) and never
        double-counted.
      </InfoNote>

      {/* Availability Modal */}
      <Modal
        open={availTarget !== null}
        title={availTarget ? `Availability: ${availTarget.fullName}` : 'Availability'}
        onClose={() => setAvailTarget(null)}
        maxWidth="max-w-2xl"
      >
        <div className="space-y-4">
          <ErrorBanner error={modalError} onDismiss={() => setModalError(null)} />
          <InfoNote>
            <strong>Strict opt-in precedence:</strong>{' '}
            <code>
              DATE_UNAVAILABLE &gt; DATE_AVAILABLE &gt; RECURRING_UNAVAILABLE &gt;
              RECURRING_AVAILABLE &gt; NOT eligible
            </code>
          </InfoNote>

          <form onSubmit={handleAddAvailability} className="grid gap-3 rounded-xl border border-slate-200 bg-slate-50 p-4 sm:grid-cols-2">
            <div>
              <label htmlFor="av-type" className="mb-1 block text-xs font-medium text-slate-700">
                Window Type
              </label>
              <select
                id="av-type"
                value={windowType}
                onChange={(e) => setWindowType(e.target.value as AvailabilityType)}
                className="w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-sm"
              >
                <option value="RECURRING_AVAILABLE">Recurring Available</option>
                <option value="RECURRING_UNAVAILABLE">Recurring Unavailable</option>
                <option value="DATE_AVAILABLE">Date Available</option>
                <option value="DATE_UNAVAILABLE">Date Unavailable</option>
              </select>
            </div>
            {windowType.startsWith('RECURRING') ? (
              <div>
                <label htmlFor="av-dow" className="mb-1 block text-xs font-medium text-slate-700">
                  Day of Week
                </label>
                <select
                  id="av-dow"
                  value={dayOfWeek}
                  onChange={(e) => setDayOfWeek(Number(e.target.value))}
                  className="w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-sm"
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
                <label htmlFor="av-date" className="mb-1 block text-xs font-medium text-slate-700">
                  Specific Date
                </label>
                <input
                  id="av-date"
                  type="date"
                  required
                  value={specificDate}
                  onChange={(e) => setSpecificDate(e.target.value)}
                  className="w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-sm"
                />
              </div>
            )}
            <div>
              <label htmlFor="av-start" className="mb-1 block text-xs font-medium text-slate-700">
                Start (IST)
              </label>
              <input
                id="av-start"
                type="time"
                required
                value={startTime}
                onChange={(e) => setStartTime(e.target.value)}
                className="w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-sm"
              />
            </div>
            <div>
              <label htmlFor="av-end" className="mb-1 block text-xs font-medium text-slate-700">
                End (IST)
              </label>
              <input
                id="av-end"
                type="time"
                required
                value={endTime}
                onChange={(e) => setEndTime(e.target.value)}
                className="w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-sm"
              />
            </div>
            <div className="sm:col-span-2 flex flex-wrap items-end gap-2">
              <div className="flex-1 min-w-[180px]">
                <label htmlFor="av-notes" className="mb-1 block text-xs font-medium text-slate-700">
                  Notes (optional)
                </label>
                <input
                  id="av-notes"
                  type="text"
                  maxLength={200}
                  value={notes}
                  onChange={(e) => setNotes(e.target.value)}
                  className="w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-sm"
                />
              </div>
              <Button type="submit" size="sm" loading={savingAvail}>
                <Plus className="h-3.5 w-3.5" />
                Add Window
              </Button>
            </div>
          </form>

          {availLoading ? (
            <LoadingBlock label="Loading availability" />
          ) : windows.length === 0 ? (
            <p className="py-4 text-center text-sm text-slate-500">
              No availability recorded (strict opt-in: NOT eligible for recovery shifts).
            </p>
          ) : (
            <ul className="divide-y divide-slate-100 rounded-xl border border-slate-200">
              {windows.map((w) => (
                <li key={w.id} className="flex items-center justify-between gap-3 px-4 py-2.5 text-xs">
                  <div className="space-y-0.5">
                    <div className="flex flex-wrap items-center gap-2">
                      <Badge
                        tone={w.windowType.endsWith('UNAVAILABLE') ? 'rose' : 'emerald'}
                      >
                        {humanizeCode(w.windowType)}
                      </Badge>
                      <span className="font-medium text-slate-800">
                        {w.specificDate ?? formatDayOfWeek(w.dayOfWeek)} ·{' '}
                        {formatTimeSlice(w.startTime)}–{formatTimeSlice(w.endTime)}
                      </span>
                    </div>
                    {w.notes && <p className="text-slate-500">{w.notes}</p>}
                  </div>
                  <button
                    type="button"
                    onClick={() => handleDeleteWindow(w.id)}
                    aria-label="Delete availability window"
                    className="rounded p-1.5 text-slate-400 hover:bg-rose-50 hover:text-rose-600"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      </Modal>

      {/* Upsert Skill Modal */}
      <Modal
        open={skillTarget !== null}
        title={skillTarget ? `Update Skill: ${skillTarget.fullName}` : 'Update Skill'}
        onClose={() => setSkillTarget(null)}
      >
        <form onSubmit={handleUpsertSkill} className="space-y-4">
          <ErrorBanner error={modalError} onDismiss={() => setModalError(null)} />
          <div>
            <label htmlFor="sk-id" className="mb-1 block text-xs font-medium text-slate-700">
              Skill
            </label>
            <select
              id="sk-id"
              value={selectedSkillId}
              onChange={(e) => setSelectedSkillId(e.target.value)}
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
            >
              {skills.map((sk) => (
                <option key={sk.id} value={sk.id}>
                  {sk.name} ({sk.code}){sk.isCertification ? ' — Certification' : ''}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label htmlFor="sk-prof" className="mb-1 block text-xs font-medium text-slate-700">
              Proficiency Level (1–3)
            </label>
            <select
              id="sk-prof"
              value={proficiency}
              onChange={(e) => setProficiency(Number(e.target.value))}
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
            >
              <option value={1}>1 — Basic</option>
              <option value={2}>2 — Competent</option>
              <option value={3}>3 — Lead / Expert</option>
            </select>
          </div>
          {selectedSkillMeta?.isCertification && (
            <>
              <label className="flex items-center gap-2 text-sm text-slate-700">
                <input
                  type="checkbox"
                  checked={certified}
                  onChange={(e) => setCertified(e.target.checked)}
                  className="rounded border-slate-300 text-brand-600"
                />
                Verified certification held
              </label>
              <div>
                <label htmlFor="sk-exp" className="mb-1 block text-xs font-medium text-slate-700">
                  Expiry Date (optional)
                </label>
                <input
                  id="sk-exp"
                  type="date"
                  value={expiresAt}
                  onChange={(e) => setExpiresAt(e.target.value)}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
            </>
          )}
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setSkillTarget(null)}>
              Cancel
            </Button>
            <Button type="submit" loading={savingSkill}>
              Save Skill Grant
            </Button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
