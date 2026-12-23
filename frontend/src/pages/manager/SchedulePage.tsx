import { AlertTriangle, CalendarDays, Moon, Plus, XCircle } from 'lucide-react';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { absenceApi, schedulingApi, workforceApi } from '../../api/services';
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorBanner,
  LoadingBlock,
  Modal,
  PageHeader,
  StatusBadge,
  SuccessBanner,
} from '../../components/ui';
import type {
  Department,
  EmployeeResponse,
  ResponsibilityResponse,
  ShiftResponse,
} from '../../types/api';
import {
  formatLocalDate,
  formatLocalTime,
  formatMinutes,
  formatShortDate,
  isOvernightShift,
  localToUtcIso,
  shiftDurationMinutes,
} from '../../utils/format';

export function SchedulePage() {
  const navigate = useNavigate();
  const [from, setFrom] = useState('2026-12-21');
  const [to, setTo] = useState('2026-12-27');
  const [deptFilter, setDeptFilter] = useState<Department | ''>('');
  const [shifts, setShifts] = useState<ShiftResponse[]>([]);
  const [employees, setEmployees] = useState<EmployeeResponse[]>([]);
  const [responsibilities, setResponsibilities] = useState<ResponsibilityResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<unknown>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [shiftModalOpen, setShiftModalOpen] = useState(false);
  const [editingShift, setEditingShift] = useState<ShiftResponse | null>(null);
  const [department, setDepartment] = useState<Department>('KITCHEN');
  const [startDate, setStartDate] = useState('2026-12-25');
  const [startTime, setStartTime] = useState('17:00');
  const [endDate, setEndDate] = useState('2026-12-25');
  const [endTime, setEndTime] = useState('23:00');
  const [assignedEmployeeId, setAssignedEmployeeId] = useState('');
  const [isPeakShift, setIsPeakShift] = useState(false);
  const [selectedRespIds, setSelectedRespIds] = useState<string[]>([]);
  const [saving, setSaving] = useState(false);
  const [modalError, setModalError] = useState<unknown>(null);

  const [absenceTarget, setAbsenceTarget] = useState<ShiftResponse | null>(null);
  const [absenceNotes, setAbsenceNotes] = useState('');
  const [reportingAbsence, setReportingAbsence] = useState(false);

  const loadData = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [shiftData, empData, respData] = await Promise.all([
        schedulingApi.listShifts({
          from,
          to,
          department: deptFilter || undefined,
        }),
        workforceApi.listEmployees(),
        workforceApi.listResponsibilities(),
      ]);
      setShifts(shiftData);
      setEmployees(empData);
      setResponsibilities(respData);
    } catch (err) {
      setError(err);
    } finally {
      setLoading(false);
    }
  }, [from, to, deptFilter]);

  useEffect(() => {
    loadData();
  }, [loadData]);

  const openCreateModal = () => {
    setEditingShift(null);
    setDepartment('KITCHEN');
    setStartDate(from);
    setStartTime('11:00');
    setEndDate(from);
    setEndTime('16:00');
    setAssignedEmployeeId('');
    setIsPeakShift(false);
    setSelectedRespIds([]);
    setModalError(null);
    setShiftModalOpen(true);
  };

  const openEditModal = (shift: ShiftResponse) => {
    setEditingShift(shift);
    setDepartment(shift.department);
    setStartDate(formatLocalDate(shift.startAt));
    setStartTime(formatLocalTime(shift.startAt));
    setEndDate(formatLocalDate(shift.endAt));
    setEndTime(formatLocalTime(shift.endAt));
    setAssignedEmployeeId(shift.assignedEmployeeId ?? '');
    setIsPeakShift(shift.isPeakShift);
    setSelectedRespIds(shift.responsibilities.map((r) => r.responsibilityId));
    setModalError(null);
    setShiftModalOpen(true);
  };

  const handleSaveShift = async (e: FormEvent) => {
    e.preventDefault();
    setModalError(null);
    const startAt = localToUtcIso(startDate, startTime);
    const endAt = localToUtcIso(endDate, endTime);
    if (new Date(endAt).getTime() <= new Date(startAt).getTime()) {
      setModalError(new Error('Shift end date/time must be strictly after start date/time.'));
      return;
    }

    setSaving(true);
    try {
      const payload = {
        department,
        startAt,
        endAt,
        assignedEmployeeId: assignedEmployeeId || null,
        isPeakShift,
        responsibilityIds: selectedRespIds,
      };
      if (editingShift) {
        await schedulingApi.updateShift(editingShift.id, {
          ...payload,
          expectedVersion: editingShift.version,
        });
        setSuccess('Shift updated successfully.');
      } else {
        await schedulingApi.createShift(payload);
        setSuccess('Shift created successfully.');
      }
      setShiftModalOpen(false);
      await loadData();
    } catch (err) {
      setModalError(err);
    } finally {
      setSaving(false);
    }
  };

  const handleCancelShift = async (shift: ShiftResponse) => {
    if (!window.confirm(`Cancel ${shift.department} shift on ${formatShortDate(shift.shiftDate)}?`)) {
      return;
    }
    setError(null);
    try {
      await schedulingApi.cancelShift(shift.id);
      setSuccess('Shift cancelled.');
      await loadData();
    } catch (err) {
      setError(err);
    }
  };

  const handleReportAbsence = async (e: FormEvent) => {
    e.preventDefault();
    if (!absenceTarget || !absenceTarget.assignedEmployeeId) return;
    setReportingAbsence(true);
    setModalError(null);
    try {
      const created = await absenceApi.report({
        shiftId: absenceTarget.id,
        employeeId: absenceTarget.assignedEmployeeId,
        reasonNotes: absenceNotes.trim() || null,
      });
      setAbsenceTarget(null);
      setAbsenceNotes('');
      navigate(`/absences/${created.id}/recovery`);
    } catch (err) {
      setModalError(err);
    } finally {
      setReportingAbsence(false);
    }
  };

  const toggleResp = (id: string) => {
    setSelectedRespIds((prev) =>
      prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id],
    );
  };

  return (
    <div>
      <PageHeader
        title="Schedule"
        subtitle="Manage shifts, assigned responsibilities, and local Asia/Kolkata times (stored in UTC)."
        actions={
          <Button onClick={openCreateModal}>
            <Plus className="h-4 w-4" />
            Add Shift
          </Button>
        }
      />

      <div className="mb-4 space-y-3">
        <ErrorBanner error={error} onDismiss={() => setError(null)} />
        <SuccessBanner message={success} onDismiss={() => setSuccess(null)} />

        <Card className="flex flex-wrap items-end gap-3 p-4">
          <div>
            <label htmlFor="sched-from" className="mb-1 block text-xs font-medium text-slate-600">
              From
            </label>
            <input
              id="sched-from"
              type="date"
              value={from}
              onChange={(e) => setFrom(e.target.value)}
              className="rounded-lg border border-slate-300 px-3 py-1.5 text-sm"
            />
          </div>
          <div>
            <label htmlFor="sched-to" className="mb-1 block text-xs font-medium text-slate-600">
              To
            </label>
            <input
              id="sched-to"
              type="date"
              value={to}
              onChange={(e) => setTo(e.target.value)}
              className="rounded-lg border border-slate-300 px-3 py-1.5 text-sm"
            />
          </div>
          <div>
            <label htmlFor="sched-dept" className="mb-1 block text-xs font-medium text-slate-600">
              Department
            </label>
            <select
              id="sched-dept"
              value={deptFilter}
              onChange={(e) => setDeptFilter(e.target.value as Department | '')}
              className="rounded-lg border border-slate-300 px-3 py-1.5 text-sm"
            >
              <option value="">All Departments</option>
              <option value="KITCHEN">Kitchen</option>
              <option value="FOH">FOH</option>
              <option value="BAR">Bar</option>
            </select>
          </div>
        </Card>
      </div>

      {loading ? (
        <LoadingBlock label="Loading shifts" />
      ) : shifts.length === 0 ? (
        <EmptyState
          icon={<CalendarDays className="h-6 w-6" />}
          title="No shifts in this date range"
          description="Adjust the filter range or add a new shift."
        />
      ) : (
        <Card className="overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full min-w-[780px] text-left text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-600">
                <tr>
                  <th className="px-4 py-3">Date &amp; Time (IST)</th>
                  <th className="px-4 py-3">Department</th>
                  <th className="px-4 py-3">Employee</th>
                  <th className="px-4 py-3">Responsibilities</th>
                  <th className="px-4 py-3">Status</th>
                  <th className="px-4 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {shifts.map((shift) => {
                  const overnight = isOvernightShift(shift.startAt, shift.endAt);
                  const mins = shiftDurationMinutes(shift.startAt, shift.endAt);
                  return (
                    <tr key={shift.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3">
                        <div className="font-medium text-slate-900">
                          {formatShortDate(shift.shiftDate)}
                        </div>
                        <div className="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs tabular-nums text-slate-600">
                          <span>
                            {formatLocalTime(shift.startAt)}–{formatLocalTime(shift.endAt)} (
                            {formatMinutes(mins)})
                          </span>
                          {overnight && (
                            <Badge tone="indigo">
                              <Moon className="h-3 w-3" />
                              Overnight
                            </Badge>
                          )}
                          {shift.isPeakShift && <Badge tone="amber">Peak</Badge>}
                        </div>
                      </td>
                      <td className="px-4 py-3">
                        <Badge tone="neutral">{shift.department}</Badge>
                      </td>
                      <td className="px-4 py-3 font-medium text-slate-800">
                        {shift.assignedEmployeeName ?? (
                          <span className="text-slate-400">Unassigned</span>
                        )}
                      </td>
                      <td className="px-4 py-3">
                        {shift.responsibilities.length === 0 ? (
                          <span className="text-xs text-slate-400">General shift</span>
                        ) : (
                          <div className="flex flex-wrap gap-1">
                            {shift.responsibilities.map((r) => (
                              <Badge
                                key={r.id}
                                tone={
                                  r.coverageStatus === 'UNCOVERED'
                                    ? 'rose'
                                    : r.criticality === 'CRITICAL'
                                      ? 'amber'
                                      : 'neutral'
                                }
                              >
                                {r.responsibilityName} ({r.coverageStatus})
                              </Badge>
                            ))}
                          </div>
                        )}
                      </td>
                      <td className="px-4 py-3">
                        <StatusBadge status={shift.status} />
                      </td>
                      <td className="px-4 py-3 text-right">
                        <div className="inline-flex items-center gap-1.5">
                          {shift.status === 'SCHEDULED' && shift.assignedEmployeeId && (
                            <Button
                              size="sm"
                              variant="secondary"
                              onClick={() => {
                                setModalError(null);
                                setAbsenceNotes('');
                                setAbsenceTarget(shift);
                              }}
                            >
                              <AlertTriangle className="h-3.5 w-3.5 text-rose-600" />
                              Absent
                            </Button>
                          )}
                          {shift.status !== 'CANCELLED' && (
                            <>
                              <Button
                                size="sm"
                                variant="ghost"
                                onClick={() => openEditModal(shift)}
                              >
                                Edit
                              </Button>
                              <button
                                type="button"
                                onClick={() => handleCancelShift(shift)}
                                aria-label="Cancel shift"
                                className="rounded p-1.5 text-slate-400 hover:bg-rose-50 hover:text-rose-600"
                              >
                                <XCircle className="h-4 w-4" />
                              </button>
                            </>
                          )}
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

      {/* Create / Edit Shift Modal */}
      <Modal
        open={shiftModalOpen}
        title={editingShift ? 'Edit Shift' : 'Create Shift'}
        onClose={() => setShiftModalOpen(false)}
      >
        <form onSubmit={handleSaveShift} className="space-y-4">
          <ErrorBanner error={modalError} onDismiss={() => setModalError(null)} />

          <div className="grid gap-4 sm:grid-cols-2">
            <div>
              <label htmlFor="m-dept" className="mb-1 block text-xs font-medium text-slate-700">
                Department
              </label>
              <select
                id="m-dept"
                value={department}
                onChange={(e) => setDepartment(e.target.value as Department)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="KITCHEN">KITCHEN</option>
                <option value="FOH">FOH</option>
                <option value="BAR">BAR</option>
              </select>
            </div>
            <div>
              <label htmlFor="m-emp" className="mb-1 block text-xs font-medium text-slate-700">
                Assigned Employee
              </label>
              <select
                id="m-emp"
                value={assignedEmployeeId}
                onChange={(e) => setAssignedEmployeeId(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="">Unassigned</option>
                {employees.map((emp) => (
                  <option key={emp.id} value={emp.id}>
                    {emp.fullName} ({emp.department})
                  </option>
                ))}
              </select>
            </div>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div>
              <label htmlFor="m-sdate" className="mb-1 block text-xs font-medium text-slate-700">
                Start Date (IST)
              </label>
              <input
                id="m-sdate"
                type="date"
                required
                value={startDate}
                onChange={(e) => setStartDate(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label htmlFor="m-stime" className="mb-1 block text-xs font-medium text-slate-700">
                Start Time (IST)
              </label>
              <input
                id="m-stime"
                type="time"
                required
                value={startTime}
                onChange={(e) => setStartTime(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label htmlFor="m-edate" className="mb-1 block text-xs font-medium text-slate-700">
                End Date (IST)
              </label>
              <input
                id="m-edate"
                type="date"
                required
                value={endDate}
                onChange={(e) => setEndDate(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label htmlFor="m-etime" className="mb-1 block text-xs font-medium text-slate-700">
                End Time (IST)
              </label>
              <input
                id="m-etime"
                type="time"
                required
                value={endTime}
                onChange={(e) => setEndTime(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
          </div>

          <label className="flex items-center gap-2 text-sm text-slate-700">
            <input
              type="checkbox"
              checked={isPeakShift}
              onChange={(e) => setIsPeakShift(e.target.checked)}
              className="rounded border-slate-300 text-brand-600 focus:ring-brand-500"
            />
            Peak service shift
          </label>

          <div>
            <p className="mb-1.5 text-xs font-medium text-slate-700">Responsibilities</p>
            <div className="grid max-h-40 gap-1.5 overflow-y-auto rounded-lg border border-slate-200 p-2.5 sm:grid-cols-2">
              {responsibilities.map((r) => (
                <label key={r.id} className="flex items-center gap-2 text-xs text-slate-700">
                  <input
                    type="checkbox"
                    checked={selectedRespIds.includes(r.id)}
                    onChange={() => toggleResp(r.id)}
                    className="rounded border-slate-300 text-brand-600"
                  />
                  <span>
                    {r.name} <span className="text-slate-400">({r.criticality})</span>
                  </span>
                </label>
              ))}
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <Button variant="secondary" onClick={() => setShiftModalOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" loading={saving}>
              {editingShift ? 'Save Changes' : 'Create Shift'}
            </Button>
          </div>
        </form>
      </Modal>

      {/* Inline Report Pre-Shift Absence Modal */}
      <Modal
        open={absenceTarget !== null}
        title="Report Pre-Shift Absence"
        onClose={() => setAbsenceTarget(null)}
      >
        {absenceTarget && (
          <form onSubmit={handleReportAbsence} className="space-y-4">
            <ErrorBanner error={modalError} onDismiss={() => setModalError(null)} />
            <div className="rounded-lg bg-slate-50 p-3 text-sm text-slate-700">
              <p className="font-semibold text-slate-900">{absenceTarget.assignedEmployeeName}</p>
              <p className="text-xs text-slate-600">
                {absenceTarget.department} · {formatShortDate(absenceTarget.shiftDate)} ·{' '}
                {formatLocalTime(absenceTarget.startAt)}–{formatLocalTime(absenceTarget.endAt)} IST
              </p>
            </div>
            <div>
              <label htmlFor="abs-notes" className="mb-1 block text-xs font-medium text-slate-700">
                Reason / notes (optional)
              </label>
              <textarea
                id="abs-notes"
                rows={3}
                maxLength={400}
                value={absenceNotes}
                onChange={(e) => setAbsenceNotes(e.target.value)}
                placeholder="e.g., Called in sick 4 hours before dinner service"
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div className="flex justify-end gap-2">
              <Button variant="secondary" onClick={() => setAbsenceTarget(null)}>
                Cancel
              </Button>
              <Button type="submit" variant="danger" loading={reportingAbsence}>
                Report Absence &amp; Open Recovery
              </Button>
            </div>
          </form>
        )}
      </Modal>
    </div>
  );
}
