import { ArrowRight, CheckCircle2, ClipboardCheck, Clock, XCircle } from 'lucide-react';
import { useCallback, useEffect, useState } from 'react';
import { recoveryApi } from '../../api/services';
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorBanner,
  LoadingBlock,
  PageHeader,
  StatusBadge,
  SuccessBanner,
} from '../../components/ui';
import type { ConsentRequestSummary } from '../../types/api';
import { formatDateTime, formatSignedMinutes, humanizeCode } from '../../utils/format';

export function MyRequestsPage() {
  const [requests, setRequests] = useState<ConsentRequestSummary[]>([]);
  const [notesById, setNotesById] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState(true);
  const [actingId, setActingId] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const loadRequests = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setRequests(await recoveryApi.listMyConsents());
    } catch (err) {
      setError(err);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadRequests();
  }, [loadRequests]);

  const handleRespond = async (req: ConsentRequestSummary, decision: 'ACCEPTED' | 'DECLINED') => {
    setActingId(req.id);
    setError(null);
    setSuccess(null);
    try {
      const updated = await recoveryApi.respondToConsent(req.id, {
        decision,
        note: notesById[req.id]?.trim() || null,
      });
      setRequests((prev) => prev.map((r) => (r.id === updated.id ? updated : r)));
      setSuccess(
        decision === 'ACCEPTED'
          ? 'You accepted the proposed recovery change. Your manager can commit once all affected staff respond.'
          : 'You declined the proposed change. Your manager has been returned to the recovery options.',
      );
    } catch (err) {
      setError(err);
      await loadRequests();
    } finally {
      setActingId(null);
    }
  };

  const pending = requests.filter((r) => r.status === 'PENDING');
  const history = requests.filter((r) => r.status !== 'PENDING');

  return (
    <div className="mx-auto max-w-2xl space-y-6">
      <PageHeader
        title="My Requests"
        subtitle="Availability never means automatic consent. Review each proposed change carefully before responding."
      />

      <ErrorBanner error={error} onDismiss={() => setError(null)} />
      <SuccessBanner message={success} onDismiss={() => setSuccess(null)} />

      {loading ? (
        <LoadingBlock label="Loading your consent requests" />
      ) : requests.length === 0 ? (
        <EmptyState
          icon={<ClipboardCheck className="h-6 w-6" />}
          title="No recovery consent requests"
          description="When a manager selects a recovery plan that affects your schedule, your request will appear here."
        />
      ) : (
        <>
          {pending.length > 0 && (
            <section className="space-y-3" aria-label="Pending consent requests">
              <h2 className="text-xs font-semibold uppercase tracking-wide text-amber-800">
                Needs Your Response ({pending.length})
              </h2>
              {pending.map((req) => (
                <Card key={req.id} className="border-amber-300 p-5 shadow-sm">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <Badge tone="amber">
                      <Clock className="h-3 w-3" />
                      Needs Response
                    </Badge>
                    <span className="text-xs text-slate-500">
                      Expires {formatDateTime(req.expiresAt)} IST
                    </span>
                  </div>

                  <p className="mt-3 text-sm font-medium text-slate-900">{req.promptSummary}</p>

                  {req.affectedChanges.length > 0 && (
                    <ul className="mt-3 space-y-2">
                      {req.affectedChanges.map((ch) => (
                        <li
                          key={ch.id}
                          className="rounded-lg border border-slate-200 bg-slate-50 p-3 text-xs"
                        >
                          <div className="flex items-center justify-between gap-2">
                            <span className="font-semibold text-slate-900">
                              {humanizeCode(ch.changeType)}
                            </span>
                            <span className="font-semibold tabular-nums text-brand-800">
                              Extra: {formatSignedMinutes(ch.deltaMinutes)}
                            </span>
                          </div>
                          <p className="mt-1 flex items-center gap-1 text-slate-700">
                            <span>{ch.fromEmployeeName ?? 'Unassigned'}</span>
                            <ArrowRight className="h-3 w-3 text-slate-400" />
                            <span className="font-medium">{ch.toEmployeeName ?? 'You'}</span>
                          </p>
                          <p className="mt-0.5 text-slate-600">{ch.impactReason}</p>
                        </li>
                      ))}
                    </ul>
                  )}

                  <div className="mt-4">
                    <label
                      htmlFor={`note-${req.id}`}
                      className="mb-1 block text-xs font-medium text-slate-600"
                    >
                      Optional note for your manager
                    </label>
                    <textarea
                      id={`note-${req.id}`}
                      rows={2}
                      maxLength={400}
                      value={notesById[req.id] ?? ''}
                      onChange={(e) =>
                        setNotesById((prev) => ({ ...prev, [req.id]: e.target.value }))
                      }
                      placeholder="Add a note (optional)..."
                      className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                    />
                  </div>

                  <div className="mt-4 grid grid-cols-2 gap-3">
                    <Button
                      variant="secondary"
                      size="lg"
                      loading={actingId === req.id}
                      onClick={() => handleRespond(req, 'DECLINED')}
                    >
                      <XCircle className="h-4 w-4 text-rose-600" />
                      Decline
                    </Button>
                    <Button
                      size="lg"
                      loading={actingId === req.id}
                      onClick={() => handleRespond(req, 'ACCEPTED')}
                    >
                      <CheckCircle2 className="h-4 w-4" />
                      Accept
                    </Button>
                  </div>
                </Card>
              ))}
            </section>
          )}

          {history.length > 0 && (
            <section className="space-y-3" aria-label="Past consent requests">
              <h2 className="text-xs font-semibold uppercase tracking-wide text-slate-500">
                History ({history.length})
              </h2>
              {history.map((req) => (
                <Card key={req.id} className="p-4">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <StatusBadge status={req.status} />
                    <span className="text-xs text-slate-500">
                      {req.respondedAt
                        ? `Responded ${formatDateTime(req.respondedAt)} IST`
                        : `Requested ${formatDateTime(req.requestedAt)} IST`}
                    </span>
                  </div>
                  <p className="mt-2 text-sm text-slate-700">{req.promptSummary}</p>
                  {req.employeeNote && (
                    <p className="mt-1 text-xs text-slate-500">Your note: {req.employeeNote}</p>
                  )}
                </Card>
              ))}
            </section>
          )}
        </>
      )}
    </div>
  );
}
