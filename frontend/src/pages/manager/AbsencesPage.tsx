import { AlertCircle, ArrowRight, CheckSquare, Plus } from 'lucide-react';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { absenceApi, schedulingApi } from '../../api/services';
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
import type { AbsenceResponse, AbsenceStatus, OutcomeStatus, ShiftResponse } from '../../types/api';
import { formatDateTime, formatLocalTime, formatShortDate } from '../../utils/format';

export function AbsencesPage() {
  const navigate = useNavigate();
  const [absences, setAbsences] = useState<AbsenceResponse[]>([]);
  const [eligibleShifts, setEligibleShifts] = useState<ShiftResponse[]>([]);
  const [statusFilter, setStatusFilter] = useState<AbsenceStatus | ''>('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<unknown>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [reportOpen, setReportOpen] = useState(false);
  const [selectedShiftId, setSelectedShiftId] = useState('');
  const [reasonNotes, setReasonNotes] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [modalError, setModalError] = useState<unknown>(null);

  const [outcomeTarget, setOutcomeTarget] = useState<AbsenceResponse | null>(null);
  const [outcomeStatus, setOutcomeStatus] = useState<OutcomeStatus>('WORKED');
  const [outcomeNotes, setOutcomeNotes] = useState('');
  const [savingOutcome, setSavingOutcome] = useState(false);

  const loadAbsences = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [absList, shiftList] = await Promise.all([
        absenceApi.list(statusFilter || undefined),
        schedulingApi.listShifts({ from: '2026-12-21', to: '2026-12-27' }),
      ]);
      setAbsences(absList);
      setEligibleShifts(shiftList.filter((s) => s.status === 'SCHEDULED' && s.assignedEmployeeId));
    } catch (err) {
      setError(err);
    } finally {
      setLoading(false);
    }
  }, [statusFilter]);

  useEffect(() => {
    loadAbsences();
  }, [loadAbsences]);

  const handleReportSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setModalError(null);
    const shift = eligibleShifts.find((s) => s.id === selectedShiftId);
    if (!shift || !shift.assignedEmployeeId) {
      setModalError(new Error('Please select a scheduled shift with an assigned employee.'));
      return;
    }
    setSubmitting(true);
    try {
      const created = await absenceApi.report({
        shiftId: shift.id,
        employeeId: shift.assignedEmployeeId,
        reasonNotes: reasonNotes.trim() || null,
      });
      setReportOpen(false);
      setSelectedShiftId('');
      setReasonNotes('');
      navigate(`/absences/${created.id}/recovery`);
    } catch (err) {
      setModalError(err);
    } finally {
      setSubmitting(false);
    }
  };

  const handleSaveOutcome = async (e: FormEvent) => {
    e.preventDefault();
    if (!outcomeTarget) return;
    setSavingOutcome(true);
    setModalError(null);
    try {
      await absenceApi.recordOutcome(outcomeTarget.id, {
        outcomeStatus,
        outcomeNotes: outcomeNotes.trim() || null,
      });
      setOutcomeTarget(null);
      setSuccess('Post-shift recovery outcome recorded.');
      await loadAbsences();
    } catch (err) {
      setModalError(err);
    } finally {
      setSavingOutcome(false);
    }
  };

  return (
    <div>
      <PageHeader
        title="Absences & Recovery"
        subtitle="Report unexpected pre-shift absences and launch consequence-aware recovery analysis."
        actions={
          <Button
            onClick={() => {
              setModalError(null);
              setSelectedShiftId(eligibleShifts[0]?.id ?? '');
              setReasonNotes('');
              setReportOpen(true);
            }}
          >
            <Plus className="h-4 w-4" />
            Report Pre-Shift Absence
          </Button>
        }
      />

      <div className="mb-4 space-y-3">
        <ErrorBanner error={error} onDismiss={() => setError(null)} />
        <SuccessBanner message={success} onDismiss={() => setSuccess(null)} />

        <div className="flex flex-wrap items-center gap-2">
          <label htmlFor="abs-filter" className="text-xs font-medium text-slate-600">
            Status:
          </label>
          <select
            id="abs-filter"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value as AbsenceStatus | '')}
            className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm"
          >
            <option value="">All statuses</option>
            <option value="OPEN">Open</option>
            <option value="OPTIONS_READY">Options Ready</option>
            <option value="AWAITING_CONSENT">Awaiting Consent</option>
            <option value="READY_FOR_APPROVAL">Ready For Approval</option>
            <option value="UNRESOLVABLE">Unresolvable</option>
            <option value="RESOLVED">Resolved</option>
          </select>
        </div>
      </div>

      {loading ? (
        <LoadingBlock label="Loading absences" />
      ) : absences.length === 0 ? (
        <EmptyState
          icon={<AlertCircle className="h-6 w-6" />}
          title="No absences reported yet"
          description="Report an unexpected pre-shift absence to generate Top-3 recovery plans or honest INFEASIBLE diagnostics."
          action={
            <Button onClick={() => setReportOpen(true)}>Report Pre-Shift Absence</Button>
          }
        />
      ) : (
        <div className="space-y-3">
          {absences.map((abs) => (
            <Card key={abs.id} className="p-5">
              <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
                <div className="space-y-1.5">
                  <div className="flex flex-wrap items-center gap-2">
                    <h3 className="text-base font-semibold text-slate-900">
                      {abs.employeeName ?? 'Employee'}
                    </h3>
                    {abs.shiftDepartment && <Badge tone="neutral">{abs.shiftDepartment}</Badge>}
                    <StatusBadge status={abs.status} />
                    {abs.outcomeStatus && <StatusBadge status={abs.outcomeStatus} />}
                  </div>
                  <p className="text-sm text-slate-600">
                    {abs.shiftDate ? formatShortDate(abs.shiftDate) : '—'}
                    {abs.shiftStartAt && abs.shiftEndAt
                      ? ` · ${formatLocalTime(abs.shiftStartAt)}–${formatLocalTime(abs.shiftEndAt)} IST`
                      : ''}
                  </p>
                  {abs.reasonNotes && (
                    <p className="text-xs text-slate-500">Reason: {abs.reasonNotes}</p>
                  )}
                  {abs.outcomeNotes && (
                    <p className="text-xs text-slate-500">Outcome note: {abs.outcomeNotes}</p>
                  )}
                  <p className="text-[11px] text-slate-400">
                    Reported {formatDateTime(abs.createdAt)} IST
                  </p>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  {abs.status === 'RESOLVED' && (
                    <Button
                      size="sm"
                      variant="secondary"
                      onClick={() => {
                        setModalError(null);
                        setOutcomeTarget(abs);
                        setOutcomeStatus(abs.outcomeStatus ?? 'WORKED');
                        setOutcomeNotes(abs.outcomeNotes ?? '');
                      }}
                    >
                      <CheckSquare className="h-3.5 w-3.5" />
                      {abs.outcomeStatus ? 'Update Outcome' : 'Record Outcome'}
                    </Button>
                  )}
                  <Link to={`/absences/${abs.id}/recovery`}>
                    <Button size="sm">
                      {abs.status === 'RESOLVED' ? 'View Recovery' : 'Open Recovery'}
                      <ArrowRight className="h-3.5 w-3.5" />
                    </Button>
                  </Link>
                </div>
              </div>
            </Card>
          ))}
        </div>
      )}

      {/* Report Absence Modal */}
      <Modal
        open={reportOpen}
        title="Report Unexpected Pre-Shift Absence"
        onClose={() => setReportOpen(false)}
      >
        <form onSubmit={handleReportSubmit} className="space-y-4">
          <ErrorBanner error={modalError} onDismiss={() => setModalError(null)} />
          {eligibleShifts.length === 0 ? (
            <p className="text-sm text-slate-600">
              No scheduled shifts with assigned employees are available in the 21–27 Dec window.
            </p>
          ) : (
            <>
              <div>
                <label htmlFor="r-shift" className="mb-1 block text-xs font-medium text-slate-700">
                  Affected Scheduled Shift
                </label>
                <select
                  id="r-shift"
                  required
                  value={selectedShiftId}
                  onChange={(e) => setSelectedShiftId(e.target.value)}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                >
                  <option value="">Select a shift...</option>
                  {eligibleShifts.map((s) => (
                    <option key={s.id} value={s.id}>
                      {formatShortDate(s.shiftDate)} {formatLocalTime(s.startAt)}–
                      {formatLocalTime(s.endAt)} · {s.department} · {s.assignedEmployeeName}
                      {s.responsibilities.length > 0
                        ? ` [${s.responsibilities.map((r) => r.responsibilityName).join(', ')}]`
                        : ''}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label htmlFor="r-reason" className="mb-1 block text-xs font-medium text-slate-700">
                  Reason / notes (optional)
                </label>
                <textarea
                  id="r-reason"
                  rows={3}
                  maxLength={400}
                  value={reasonNotes}
                  onChange={(e) => setReasonNotes(e.target.value)}
                  placeholder="Describe the pre-shift unavailability..."
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div className="flex justify-end gap-2">
                <Button variant="secondary" onClick={() => setReportOpen(false)}>
                  Cancel
                </Button>
                <Button type="submit" variant="danger" loading={submitting}>
                  Report Absence
                </Button>
              </div>
            </>
          )}
        </form>
      </Modal>

      {/* Record Outcome Modal */}
      <Modal
        open={outcomeTarget !== null}
        title="Record Post-Shift Outcome"
        onClose={() => setOutcomeTarget(null)}
      >
        <form onSubmit={handleSaveOutcome} className="space-y-4">
          <ErrorBanner error={modalError} onDismiss={() => setModalError(null)} />
          <div>
            <label htmlFor="out-status" className="mb-1 block text-xs font-medium text-slate-700">
              Outcome
            </label>
            <select
              id="out-status"
              value={outcomeStatus}
              onChange={(e) => setOutcomeStatus(e.target.value as OutcomeStatus)}
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="WORKED">Worked smoothly</option>
              <option value="PARTIAL_ISSUE">Partial issue</option>
              <option value="REQUIRED_RE_RECOVERY">Required re-recovery</option>
            </select>
          </div>
          <div>
            <label htmlFor="out-notes" className="mb-1 block text-xs font-medium text-slate-700">
              Notes (optional)
            </label>
            <textarea
              id="out-notes"
              rows={3}
              maxLength={400}
              value={outcomeNotes}
              onChange={(e) => setOutcomeNotes(e.target.value)}
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setOutcomeTarget(null)}>
              Cancel
            </Button>
            <Button type="submit" loading={savingOutcome}>
              Save Outcome
            </Button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
