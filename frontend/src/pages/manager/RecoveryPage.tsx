import {
  AlertOctagon,
  AlertTriangle,
  ArrowLeft,
  ArrowRight,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Play,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
} from 'lucide-react';
import { useCallback, useEffect, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { absenceApi, recoveryApi } from '../../api/services';
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorBanner,
  InfoNote,
  LoadingBlock,
  PageHeader,
  StatusBadge,
  SuccessBanner,
} from '../../components/ui';
import type {
  AbsenceResponse,
  ConsentRequestSummary,
  RecoveryPlanResponse,
  RecoveryRunResponse,
} from '../../types/api';
import {
  formatDateTime,
  formatLocalTime,
  formatMinutes,
  formatShortDate,
  formatSignedMinutes,
  humanizeCode,
  scoreTotal,
} from '../../utils/format';

const RUN_STORAGE_PREFIX = 'crewsync.lastRunId.';

function storedRunId(absenceId: string): string | null {
  try {
    return sessionStorage.getItem(RUN_STORAGE_PREFIX + absenceId);
  } catch {
    return null;
  }
}

function saveRunId(absenceId: string, runId: string): void {
  try {
    sessionStorage.setItem(RUN_STORAGE_PREFIX + absenceId, runId);
  } catch {
    // Ignore storage restrictions
  }
}

export function RecoveryPage() {
  const { id: absenceId } = useParams<{ id: string }>();
  const [searchParams] = useSearchParams();
  const queryRunId = searchParams.get('runId');

  const [absence, setAbsence] = useState<AbsenceResponse | null>(null);
  const [run, setRun] = useState<RecoveryRunResponse | null>(null);
  const [consentsByPlan, setConsentsByPlan] = useState<Record<string, ConsentRequestSummary[]>>({});
  const [manualRunId, setManualRunId] = useState('');
  const [expandedScores, setExpandedScores] = useState<Record<string, boolean>>({});
  const [loading, setLoading] = useState(true);
  const [running, setRunning] = useState(false);
  const [actingPlanId, setActingPlanId] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const loadAbsenceAndRun = useCallback(
    async (explicitRunId?: string) => {
      if (!absenceId) return;
      setError(null);
      try {
        const absData = await absenceApi.get(absenceId);
        setAbsence(absData);
        const runIdToLoad = explicitRunId ?? queryRunId ?? storedRunId(absenceId);
        if (runIdToLoad) {
          try {
            const runData = await recoveryApi.getRun(runIdToLoad);
            if (runData.absenceId === absenceId) {
              setRun(runData);
              saveRunId(absenceId, runIdToLoad);
            }
          } catch {
            // Keep absence visible even if a cached run ID is no longer found
          }
        }
      } catch (err) {
        setError(err);
      } finally {
        setLoading(false);
      }
    },
    [absenceId, queryRunId],
  );

  useEffect(() => {
    loadAbsenceAndRun();
  }, [loadAbsenceAndRun]);

  const handleRunRecovery = async () => {
    if (!absenceId) return;
    setRunning(true);
    setError(null);
    setSuccess(null);
    try {
      const result = await recoveryApi.run(absenceId);
      setRun(result);
      setConsentsByPlan({});
      saveRunId(absenceId, result.runId);
      const updatedAbs = await absenceApi.get(absenceId);
      setAbsence(updatedAbs);
      if (result.status === 'FEASIBLE_PLANS_FOUND') {
        setSuccess(
          `Generated ${result.plans.length} feasible recovery option(s) in ${result.durationMs} ms.`,
        );
      }
    } catch (err) {
      setError(err);
    } finally {
      setRunning(false);
    }
  };

  const handleLoadManualRun = async () => {
    const trimmed = manualRunId.trim();
    if (!trimmed) return;
    setError(null);
    try {
      const runData = await recoveryApi.getRun(trimmed);
      setRun(runData);
      if (absenceId) saveRunId(absenceId, runData.runId);
      setManualRunId('');
      setSuccess('Loaded recovery run.');
    } catch (err) {
      setError(err);
    }
  };

  const handleSelectPlan = async (plan: RecoveryPlanResponse) => {
    setActingPlanId(plan.planId);
    setError(null);
    setSuccess(null);
    try {
      const result = await recoveryApi.selectPlan(plan.planId);
      setConsentsByPlan((prev) => ({ ...prev, [plan.planId]: result.consentRequests }));
      setSuccess(
        `Plan #${plan.rankOrder} selected — created ${result.consentRequests.length} atomic consent request(s).`,
      );
      await loadAbsenceAndRun(run?.runId);
    } catch (err) {
      setError(err);
    } finally {
      setActingPlanId(null);
    }
  };

  const handleRejectPlan = async (plan: RecoveryPlanResponse) => {
    if (!window.confirm(`Reject Plan #${plan.rankOrder} and cancel any active consent requests?`)) {
      return;
    }
    setActingPlanId(plan.planId);
    setError(null);
    setSuccess(null);
    try {
      const result = await recoveryApi.rejectPlan(plan.planId);
      setSuccess(
        `Plan #${plan.rankOrder} rejected (${result.cancelledConsentRequests} consent request(s) cancelled).`,
      );
      await loadAbsenceAndRun(run?.runId);
    } catch (err) {
      setError(err);
    } finally {
      setActingPlanId(null);
    }
  };

  const handleCommitPlan = async (plan: RecoveryPlanResponse) => {
    if (
      !window.confirm(
        `Approve & commit Plan #${plan.rankOrder}? Backend will re-verify all H1–H6 rules and lock affected shifts atomically.`,
      )
    ) {
      return;
    }
    setActingPlanId(plan.planId);
    setError(null);
    setSuccess(null);
    try {
      const result = await recoveryApi.commitPlan(plan.planId, plan.version);
      setSuccess(
        `Plan #${plan.rankOrder} committed atomically (${result.shiftsUpdated} shift(s) updated, ${result.ledgerEntriesCreated} ledger entr${result.ledgerEntriesCreated === 1 ? 'y' : 'ies'}).`,
      );
      await loadAbsenceAndRun(run?.runId);
    } catch (err) {
      setError(err);
    } finally {
      setActingPlanId(null);
    }
  };

  const canRunRecovery =
    absence !== null &&
    (absence.status === 'OPEN' ||
      absence.status === 'OPTIONS_READY' ||
      absence.status === 'UNRESOLVABLE');

  const isStaleError = error instanceof ApiError && error.code === 'STALE_SCHEDULE';

  if (loading) return <LoadingBlock label="Loading recovery workspace" />;

  if (!absence) {
    return (
      <div className="space-y-4">
        <Link to="/absences" className="inline-flex items-center gap-1 text-sm text-brand-700 hover:underline">
          <ArrowLeft className="h-4 w-4" />
          Back to Absences
        </Link>
        <ErrorBanner error={error} />
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <div>
        <Link
          to="/absences"
          className="mb-2 inline-flex items-center gap-1 text-xs font-medium text-slate-600 hover:text-slate-900"
        >
          <ArrowLeft className="h-3.5 w-3.5" />
          Back to Absences
        </Link>
        <PageHeader
          title={`Recovery: ${absence.employeeName ?? 'Employee'} absent`}
          subtitle={`${absence.shiftDepartment ?? ''} · ${absence.shiftDate ? formatShortDate(absence.shiftDate) : ''} ${
            absence.shiftStartAt && absence.shiftEndAt
              ? `${formatLocalTime(absence.shiftStartAt)}–${formatLocalTime(absence.shiftEndAt)} IST`
              : ''
          }${absence.reasonNotes ? ` · ${absence.reasonNotes}` : ''}`}
          actions={
            <div className="flex flex-wrap items-center gap-2">
              <StatusBadge status={absence.status} />
              {run && (
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() => loadAbsenceAndRun(run.runId)}
                >
                  <RefreshCw className="h-3.5 w-3.5" />
                  Refresh Status
                </Button>
              )}
              {canRunRecovery && (
                <Button onClick={handleRunRecovery} loading={running}>
                  <Play className="h-4 w-4" />
                  {run ? 'Re-run Recovery Analysis' : 'Run Recovery Analysis'}
                </Button>
              )}
            </div>
          }
        />
      </div>

      <ErrorBanner
        error={error}
        onDismiss={() => setError(null)}
        action={
          isStaleError && canRunRecovery ? (
            <Button size="sm" onClick={handleRunRecovery} loading={running}>
              Re-run Recovery Analysis
            </Button>
          ) : undefined
        }
      />
      <SuccessBanner message={success} onDismiss={() => setSuccess(null)} />

      {/* Run metadata strip or reload by ID */}
      {run ? (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-200 bg-white px-4 py-3 text-xs text-slate-600">
          <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
            <span>
              Run status: <StatusBadge status={run.status} />
            </span>
            <span className="tabular-nums">
              Engine <strong>v{run.engineVersion}</strong>
            </span>
            <span className="tabular-nums">
              Depth: <strong>{run.maxChainDepth}</strong>
            </span>
            <span className="tabular-nums">
              Evaluated nodes: <strong>{run.evaluatedNodes}</strong>
            </span>
            <span className="tabular-nums">
              Duration: <strong>{run.durationMs} ms</strong>
            </span>
            <span>Generated: {formatDateTime(run.createdAt)} IST</span>
          </div>
          <code className="rounded bg-slate-100 px-2 py-0.5 text-[10px] text-slate-600">
            Hash: {run.baseScheduleSnapshotHash.slice(0, 12)}…
          </code>
        </div>
      ) : (
        <Card className="p-5">
          <EmptyState
            icon={<Play className="h-6 w-6 text-brand-600" />}
            title="No recovery run loaded yet"
            description="Run deterministic recovery analysis to evaluate direct replacements, duty sharing, and 2-step cascades under H1–H6 hard constraints."
            action={
              canRunRecovery ? (
                <Button onClick={handleRunRecovery} loading={running}>
                  <Play className="h-4 w-4" />
                  Run Recovery Analysis
                </Button>
              ) : undefined
            }
          />
          <div className="mt-4 flex flex-wrap items-center justify-center gap-2 text-xs">
            <label htmlFor="manual-run-id" className="text-slate-500">
              Or load an existing run ID:
            </label>
            <input
              id="manual-run-id"
              type="text"
              value={manualRunId}
              onChange={(e) => setManualRunId(e.target.value)}
              placeholder="UUID"
              className="w-64 rounded-lg border border-slate-300 px-2.5 py-1 text-xs"
            />
            <Button size="sm" variant="secondary" onClick={handleLoadManualRun}>
              Load
            </Button>
          </div>
        </Card>
      )}

      {/* Honest INFEASIBLE / Truncated Diagnostic Panel */}
      {run && run.status === 'INFEASIBLE' && (
        <section
          aria-label="Infeasible recovery diagnostics"
          className={`rounded-2xl border-2 p-6 ${
            run.diagnostics.truncatedBySafetyGuard
              ? 'border-amber-300 bg-amber-50'
              : 'border-rose-300 bg-rose-50'
          }`}
        >
          <div className="flex items-start gap-3">
            {run.diagnostics.truncatedBySafetyGuard ? (
              <ShieldAlert className="mt-0.5 h-6 w-6 shrink-0 text-amber-700" />
            ) : (
              <AlertOctagon className="mt-0.5 h-6 w-6 shrink-0 text-rose-700" />
            )}
            <div className="space-y-2">
              <div className="flex flex-wrap items-center gap-2">
                <h2 className="text-lg font-semibold text-slate-900">
                  {run.diagnostics.truncatedBySafetyGuard
                    ? 'Search Incomplete — Safety Guard Reached'
                    : 'No Feasible Recovery Plan Exists (Proven INFEASIBLE)'}
                </h2>
                <Badge tone={run.diagnostics.truncatedBySafetyGuard ? 'amber' : 'rose'}>
                  {run.diagnostics.truncatedBySafetyGuard ? 'NOT Proven Infeasible' : 'Pure INFEASIBLE'}
                </Badge>
              </div>
              <p className="text-sm text-slate-700">
                {run.diagnostics.truncatedBySafetyGuard
                  ? 'The bounded search stopped at maxNodes or the 1,000 ms safety budget before inspecting every candidate. CrewSync does NOT claim infeasibility is proven.'
                  : 'Every active employee was evaluated against H1–H6 hard constraints (including strict opt-in availability, unexpired certifications, minimum rest, and the 48h weekly hard cap). Zero fully compliant plans exist — CrewSync never fabricates a feasible plan or overrides hard rules.'}
              </p>
            </div>
          </div>

          {run.diagnostics.gaps.map((gap) => (
            <div key={gap.shiftId} className="mt-5 grid gap-4 md:grid-cols-2">
              <div className="rounded-xl border border-black/10 bg-white p-4">
                <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-600">
                  Rejection Breakdown ({gap.candidatesEvaluated} direct candidate(s) evaluated)
                </h3>
                {Object.keys(gap.rejectionCounts).length === 0 ? (
                  <p className="text-xs text-slate-500">No rejection counts recorded.</p>
                ) : (
                  <ul className="divide-y divide-slate-100 text-sm">
                    {Object.entries(gap.rejectionCounts).map(([code, count]) => (
                      <li key={code} className="flex items-center justify-between py-1.5">
                        <span className="text-slate-700">{humanizeCode(code)}</span>
                        <span className="rounded bg-rose-100 px-2 py-0.5 text-xs font-semibold tabular-nums text-rose-800">
                          {count}
                        </span>
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              <div className="rounded-xl border border-black/10 bg-white p-4">
                <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-slate-600">
                  Suggested Next Steps
                </h3>
                <ul className="space-y-2 text-sm text-slate-700">
                  {gap.suggestedActions.map((tip, idx) => (
                    <li key={idx} className="flex items-start gap-2">
                      <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-amber-600" />
                      <span>{tip}</span>
                    </li>
                  ))}
                </ul>
              </div>
            </div>
          ))}
        </section>
      )}

      {/* Signature Top-3 Recovery Comparison Cards */}
      {run && run.status === 'FEASIBLE_PLANS_FOUND' && run.plans.length > 0 && (
        <section aria-label="Recovery plan comparison" className="space-y-4">
          <div className="grid gap-5 xl:grid-cols-3">
            {run.plans.map((plan) => {
              const total = scoreTotal(plan.scoreBreakdown);
              const maxComponent = Math.max(
                1,
                plan.scoreBreakdown.overtimePenalty,
                plan.scoreBreakdown.perturbationPenalty,
                plan.scoreBreakdown.fairnessPenalty,
              );
              const isExpanded = Boolean(expandedScores[plan.planId]);
              const planConsents = consentsByPlan[plan.planId] ?? [];
              const isRecommended = plan.rankOrder === 1;
              const isBusy = actingPlanId === plan.planId;

              return (
                <Card
                  key={plan.planId}
                  className={`flex flex-col overflow-hidden ${
                    isRecommended ? 'border-brand-400 ring-2 ring-brand-500/20' : ''
                  }`}
                >
                  {/* Card Header */}
                  <div
                    className={`border-b px-5 py-4 ${
                      isRecommended
                        ? 'border-brand-200 bg-brand-50/70'
                        : 'border-slate-200 bg-slate-50/60'
                    }`}
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div className="flex items-center gap-2">
                        <span className="inline-flex h-6 w-6 items-center justify-center rounded-full bg-slate-900 text-xs font-semibold tabular-nums text-white">
                          #{plan.rankOrder}
                        </span>
                        <Badge tone={isRecommended ? 'teal' : 'neutral'}>{plan.badgeLabel}</Badge>
                      </div>
                      <StatusBadge status={plan.approvalStatus} />
                    </div>
                    <p className="mt-2 text-sm font-semibold text-slate-900">
                      {humanizeCode(plan.planType)}
                    </p>
                    <div className="mt-1.5 inline-flex items-center gap-1 text-xs font-medium text-emerald-700">
                      <ShieldCheck className="h-3.5 w-3.5" />
                      All 6 Hard Rules (H1–H6) Passed
                    </div>
                  </div>

                  {/* Key Metrics */}
                  <div className="grid grid-cols-2 gap-px border-b border-slate-200 bg-slate-200 text-center sm:grid-cols-4 xl:grid-cols-2">
                    <div className="bg-white p-3">
                      <p className="text-[11px] text-slate-500">Total Penalty</p>
                      <p className="text-lg font-semibold tabular-nums text-slate-900">
                        {Number(plan.totalPenalty).toFixed(1)}
                      </p>
                    </div>
                    <div className="bg-white p-3">
                      <p className="text-[11px] text-slate-500">OT Added</p>
                      <p
                        className={`text-lg font-semibold tabular-nums ${
                          plan.overtimeMinutesAdded > 0 ? 'text-amber-700' : 'text-emerald-700'
                        }`}
                      >
                        {plan.overtimeMinutesAdded > 0
                          ? `+${formatMinutes(plan.overtimeMinutesAdded)}`
                          : '0m'}
                      </p>
                    </div>
                    <div className="bg-white p-3">
                      <p className="text-[11px] text-slate-500">Changes</p>
                      <p className="text-sm font-semibold tabular-nums text-slate-800">
                        {plan.changesCount} step(s)
                      </p>
                    </div>
                    <div className="bg-white p-3">
                      <p className="text-[11px] text-slate-500">Affected / Uncovered</p>
                      <p className="text-sm font-semibold tabular-nums text-slate-800">
                        {plan.employeesAffectedCount} staff · {plan.uncoveredDutiesCount} gaps
                      </p>
                    </div>
                  </div>

                  {/* Body: Explanation + Action Chain + Score Breakdown */}
                  <div className="flex flex-1 flex-col gap-4 p-5">
                    <p className="text-xs leading-relaxed text-slate-700">
                      {plan.explanationSummary}
                    </p>

                    <div>
                      <h3 className="mb-2 text-[11px] font-semibold uppercase tracking-wide text-slate-500">
                        Proposed Assignment Chain
                      </h3>
                      <ol className="space-y-2">
                        {plan.changes.map((ch) => (
                          <li
                            key={ch.id}
                            className="rounded-lg border border-slate-200 bg-slate-50 p-2.5 text-xs"
                          >
                            <div className="flex items-center justify-between gap-2">
                              <span className="font-semibold text-slate-900">
                                Step {ch.stepOrder} · {humanizeCode(ch.changeType)}
                              </span>
                              <span
                                className={`tabular-nums font-medium ${
                                  ch.deltaMinutes > 0 ? 'text-amber-700' : 'text-slate-600'
                                }`}
                              >
                                {formatSignedMinutes(ch.deltaMinutes)}
                              </span>
                            </div>
                            <p className="mt-1 flex flex-wrap items-center gap-1 font-medium text-slate-800">
                              <span>{ch.fromEmployeeName ?? 'Unassigned'}</span>
                              <ArrowRight className="h-3 w-3 text-slate-400" />
                              <span className="text-brand-800">
                                {ch.toEmployeeName ?? 'Unassigned'}
                              </span>
                            </p>
                            <p className="mt-0.5 text-[11px] text-slate-600">{ch.impactReason}</p>
                          </li>
                        ))}
                      </ol>
                    </div>

                    {/* Expandable Score Breakdown */}
                    <div className="rounded-lg border border-slate-200">
                      <button
                        type="button"
                        onClick={() =>
                          setExpandedScores((prev) => ({
                            ...prev,
                            [plan.planId]: !prev[plan.planId],
                          }))
                        }
                        aria-expanded={isExpanded}
                        className="flex w-full items-center justify-between px-3 py-2 text-xs font-medium text-slate-700 hover:bg-slate-50"
                      >
                        <span>Score Breakdown (1 pt ≈ 1 min OT)</span>
                        {isExpanded ? (
                          <ChevronUp className="h-4 w-4 text-slate-400" />
                        ) : (
                          <ChevronDown className="h-4 w-4 text-slate-400" />
                        )}
                      </button>
                      {isExpanded && (
                        <div className="space-y-2 border-t border-slate-200 p-3 text-xs tabular-nums">
                          {[
                            {
                              label: 'S1 Overtime',
                              value: plan.scoreBreakdown.overtimePenalty,
                              color: 'bg-amber-500',
                            },
                            {
                              label: 'S2 Perturbation',
                              value: plan.scoreBreakdown.perturbationPenalty,
                              color: 'bg-indigo-500',
                            },
                            {
                              label: 'S3 Fairness',
                              value: plan.scoreBreakdown.fairnessPenalty,
                              color: 'bg-brand-600',
                            },
                          ].map((row) => (
                            <div key={row.label}>
                              <div className="mb-1 flex justify-between">
                                <span className="text-slate-600">{row.label}</span>
                                <span className="font-medium text-slate-900">
                                  {row.value.toFixed(2)} pts
                                </span>
                              </div>
                              <div className="h-1.5 w-full overflow-hidden rounded-full bg-slate-100">
                                <div
                                  className={`h-full rounded-full ${row.color}`}
                                  style={{ width: `${Math.round((row.value / maxComponent) * 100)}%` }}
                                />
                              </div>
                            </div>
                          ))}
                          <div className="flex justify-between border-t border-slate-100 pt-1.5 font-semibold text-slate-900">
                            <span>Total</span>
                            <span>{total.toFixed(2)} pts</span>
                          </div>
                        </div>
                      )}
                    </div>

                    {/* Consent Requests Created This Session */}
                    {planConsents.length > 0 && (
                      <div className="rounded-lg border border-amber-200 bg-amber-50/70 p-3 text-xs">
                        <p className="mb-1.5 font-semibold text-amber-950">
                          Consent Requests Sent ({planConsents.length})
                        </p>
                        <ul className="space-y-1">
                          {planConsents.map((c) => (
                            <li key={c.id} className="flex items-center justify-between gap-2">
                              <span className="font-medium text-slate-800">
                                {c.employeeName ?? c.employeeId}
                              </span>
                              <StatusBadge status={c.status} />
                            </li>
                          ))}
                        </ul>
                      </div>
                    )}

                    {/* Actions Footer */}
                    <div className="mt-auto flex flex-col gap-2 pt-2">
                      {plan.approvalStatus === 'DRAFT' && absence.status === 'OPTIONS_READY' && (
                        <Button
                          onClick={() => handleSelectPlan(plan)}
                          loading={isBusy}
                          className="w-full"
                        >
                          Request Employee Consent
                        </Button>
                      )}

                      {plan.approvalStatus === 'SELECTED_FOR_CONSENT' && (
                        <>
                          <InfoNote>
                            Waiting for all affected employees to <strong>Accept</strong> in their
                            portal. Click <strong>Refresh Status</strong> after they respond.
                          </InfoNote>
                          <Button
                            variant="danger"
                            size="sm"
                            onClick={() => handleRejectPlan(plan)}
                            loading={isBusy}
                          >
                            Reject / Abandon Plan
                          </Button>
                        </>
                      )}

                      {plan.approvalStatus === 'READY_FOR_APPROVAL' && (
                        <>
                          <Button
                            onClick={() => handleCommitPlan(plan)}
                            loading={isBusy}
                            className="w-full"
                          >
                            <CheckCircle2 className="h-4 w-4" />
                            Approve &amp; Commit Plan
                          </Button>
                          <Button
                            variant="secondary"
                            size="sm"
                            onClick={() => handleRejectPlan(plan)}
                            loading={isBusy}
                          >
                            Reject Plan
                          </Button>
                        </>
                      )}

                      {plan.approvalStatus === 'APPROVED_COMMITTED' && (
                        <div className="flex items-center gap-2 rounded-lg bg-emerald-50 p-2.5 text-xs font-medium text-emerald-800">
                          <CheckCircle2 className="h-4 w-4 shrink-0" />
                          <span>
                            Committed{' '}
                            {plan.approvedAt ? `${formatDateTime(plan.approvedAt)} IST` : ''}
                          </span>
                        </div>
                      )}
                    </div>
                  </div>
                </Card>
              );
            })}
          </div>

          <InfoNote>
            <strong>Note:</strong> The backend returns per-plan consent rows from{' '}
            <code>POST /recovery-plans/:id/select</code> and updates each plan&apos;s aggregate{' '}
            <code>approvalStatus</code> in <code>GET /recovery-runs/:runId</code>. Detailed per-employee
            consent rows after a full browser reload are not currently exposed by a manager read endpoint.
          </InfoNote>
        </section>
      )}
    </div>
  );
}
