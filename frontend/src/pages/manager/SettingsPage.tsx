import { FileText, Save, Sliders } from 'lucide-react';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { recoveryApi, settingsApi } from '../../api/services';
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
import type { PagedAuditLogsResponse, UpdateSettingsRequest } from '../../types/api';
import { formatDateTime, humanizeCode } from '../../utils/format';

export function SettingsPage() {
  const [tab, setTab] = useState<'rules' | 'audit'>('rules');
  const [form, setForm] = useState<UpdateSettingsRequest | null>(null);
  const [audit, setAudit] = useState<PagedAuditLogsResponse | null>(null);
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const loadSettings = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const s = await settingsApi.get();
      setForm({
        restaurantName: s.restaurantName,
        timezone: s.timezone,
        minRestMinutes: s.minRestMinutes,
        maxDailyMinutes: s.maxDailyMinutes,
        maxWeeklyMinutes: s.maxWeeklyMinutes,
        overtimeThresholdWeeklyMinutes: s.overtimeThresholdWeeklyMinutes,
        fairnessLookbackDays: s.fairnessLookbackDays,
        maxChainDepth: s.maxChainDepth,
        consentTimeoutMinutes: s.consentTimeoutMinutes,
      });
    } catch (err) {
      setError(err);
    } finally {
      setLoading(false);
    }
  }, []);

  const loadAudit = useCallback(async (pageNum: number) => {
    setLoading(true);
    setError(null);
    try {
      const data = await recoveryApi.auditLogs(pageNum, 15);
      setAudit(data);
    } catch (err) {
      setError(err);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (tab === 'rules') {
      loadSettings();
    } else {
      loadAudit(page);
    }
  }, [tab, page, loadSettings, loadAudit]);

  const handleSaveSettings = async (e: FormEvent) => {
    e.preventDefault();
    if (!form) return;
    setError(null);
    setSuccess(null);

    if (form.overtimeThresholdWeeklyMinutes > form.maxWeeklyMinutes) {
      setError(new Error('Overtime threshold cannot exceed the weekly hard cap.'));
      return;
    }

    setSaving(true);
    try {
      await settingsApi.update(form);
      setSuccess('Demo operational rules saved and recorded in the audit log.');
    } catch (err) {
      setError(err);
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-6">
      <PageHeader
        title="Audit & Rules"
        subtitle="Configure fictional demo constraints and inspect the append-only decision trail."
      />

      <div className="flex gap-2 border-b border-slate-200">
        <button
          type="button"
          onClick={() => setTab('rules')}
          className={`inline-flex items-center gap-2 border-b-2 px-4 py-2.5 text-sm font-medium transition-colors ${
            tab === 'rules'
              ? 'border-brand-700 text-brand-800'
              : 'border-transparent text-slate-500 hover:text-slate-800'
          }`}
        >
          <Sliders className="h-4 w-4" />
          Demo Rules
        </button>
        <button
          type="button"
          onClick={() => setTab('audit')}
          className={`inline-flex items-center gap-2 border-b-2 px-4 py-2.5 text-sm font-medium transition-colors ${
            tab === 'audit'
              ? 'border-brand-700 text-brand-800'
              : 'border-transparent text-slate-500 hover:text-slate-800'
          }`}
        >
          <FileText className="h-4 w-4" />
          Audit Log
        </button>
      </div>

      <ErrorBanner error={error} onDismiss={() => setError(null)} />
      <SuccessBanner message={success} onDismiss={() => setSuccess(null)} />

      {loading ? (
        <LoadingBlock label="Loading settings" />
      ) : tab === 'rules' && form ? (
        <div className="max-w-3xl space-y-4">
          <InfoNote>
            <strong>Disclaimer:</strong> Default values (<code>540m / 9h daily</code>,{' '}
            <code>2880m / 48h weekly hard cap</code>, <code>600m / 10h min rest</code>,{' '}
            <code>2400m / 40h OT threshold</code>, <code>Asia/Kolkata</code>) are configurable
            fictional demo constraints — not legal compliance presets.
          </InfoNote>
          <Card className="p-6">
            <form onSubmit={handleSaveSettings} className="grid gap-4 sm:grid-cols-2">
              <div className="sm:col-span-2">
                <label htmlFor="s-name" className="mb-1 block text-xs font-medium text-slate-700">
                  Restaurant Name
                </label>
                <input
                  id="s-name"
                  type="text"
                  required
                  value={form.restaurantName}
                  onChange={(e) => setForm({ ...form, restaurantName: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label htmlFor="s-tz" className="mb-1 block text-xs font-medium text-slate-700">
                  Timezone (IANA)
                </label>
                <input
                  id="s-tz"
                  type="text"
                  required
                  value={form.timezone}
                  onChange={(e) => setForm({ ...form, timezone: e.target.value })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label htmlFor="s-rest" className="mb-1 block text-xs font-medium text-slate-700">
                  Minimum Rest (minutes)
                </label>
                <input
                  id="s-rest"
                  type="number"
                  min={0}
                  max={1440}
                  value={form.minRestMinutes}
                  onChange={(e) => setForm({ ...form, minRestMinutes: Number(e.target.value) })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm tabular-nums"
                />
              </div>
              <div>
                <label htmlFor="s-daily" className="mb-1 block text-xs font-medium text-slate-700">
                  Max Daily (minutes)
                </label>
                <input
                  id="s-daily"
                  type="number"
                  min={60}
                  max={960}
                  value={form.maxDailyMinutes}
                  onChange={(e) => setForm({ ...form, maxDailyMinutes: Number(e.target.value) })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm tabular-nums"
                />
              </div>
              <div>
                <label htmlFor="s-weekly" className="mb-1 block text-xs font-medium text-slate-700">
                  Max Weekly Hard Cap (minutes)
                </label>
                <input
                  id="s-weekly"
                  type="number"
                  min={60}
                  max={4320}
                  value={form.maxWeeklyMinutes}
                  onChange={(e) => setForm({ ...form, maxWeeklyMinutes: Number(e.target.value) })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm tabular-nums"
                />
              </div>
              <div>
                <label htmlFor="s-ot" className="mb-1 block text-xs font-medium text-slate-700">
                  Soft OT Threshold (minutes)
                </label>
                <input
                  id="s-ot"
                  type="number"
                  min={1}
                  max={4320}
                  value={form.overtimeThresholdWeeklyMinutes}
                  onChange={(e) =>
                    setForm({ ...form, overtimeThresholdWeeklyMinutes: Number(e.target.value) })
                  }
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm tabular-nums"
                />
              </div>
              <div>
                <label htmlFor="s-lookback" className="mb-1 block text-xs font-medium text-slate-700">
                  Fairness Lookback (days)
                </label>
                <input
                  id="s-lookback"
                  type="number"
                  min={7}
                  max={90}
                  value={form.fairnessLookbackDays}
                  onChange={(e) =>
                    setForm({ ...form, fairnessLookbackDays: Number(e.target.value) })
                  }
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm tabular-nums"
                />
              </div>
              <div>
                <label htmlFor="s-depth" className="mb-1 block text-xs font-medium text-slate-700">
                  Max Cascade Depth
                </label>
                <select
                  id="s-depth"
                  value={form.maxChainDepth}
                  onChange={(e) => setForm({ ...form, maxChainDepth: Number(e.target.value) })}
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
                >
                  <option value={1}>1 (Direct only)</option>
                  <option value={2}>2 (Direct + 2-step cascade)</option>
                </select>
              </div>
              <div>
                <label htmlFor="s-timeout" className="mb-1 block text-xs font-medium text-slate-700">
                  Consent Timeout (minutes)
                </label>
                <input
                  id="s-timeout"
                  type="number"
                  min={15}
                  max={1440}
                  value={form.consentTimeoutMinutes}
                  onChange={(e) =>
                    setForm({ ...form, consentTimeoutMinutes: Number(e.target.value) })
                  }
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm tabular-nums"
                />
              </div>
              <div className="sm:col-span-2 flex justify-end pt-2">
                <Button type="submit" loading={saving}>
                  <Save className="h-4 w-4" />
                  Save Rules
                </Button>
              </div>
            </form>
          </Card>
        </div>
      ) : (
        <div className="space-y-4">
          {!audit || audit.content.length === 0 ? (
            <EmptyState
              icon={<FileText className="h-6 w-6" />}
              title="No audit records yet"
              description="Changes to settings, shifts, absences, consent, and recovery commits will appear here."
            />
          ) : (
            <Card className="overflow-hidden">
              <div className="overflow-x-auto">
                <table className="w-full min-w-[720px] text-left text-xs">
                  <thead className="border-b border-slate-200 bg-slate-50 font-semibold uppercase tracking-wide text-slate-600">
                    <tr>
                      <th className="px-4 py-3">Timestamp (IST)</th>
                      <th className="px-4 py-3">Action</th>
                      <th className="px-4 py-3">Entity</th>
                      <th className="px-4 py-3">Correlation Ref</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {audit.content.map((entry) => (
                      <tr key={entry.id} className="hover:bg-slate-50/70">
                        <td className="px-4 py-3 tabular-nums text-slate-600">
                          {formatDateTime(entry.createdAt)}
                        </td>
                        <td className="px-4 py-3">
                          <Badge tone="teal">{humanizeCode(entry.action)}</Badge>
                        </td>
                        <td className="px-4 py-3 text-slate-700">
                          <span className="font-medium">{humanizeCode(entry.entityType)}</span>
                          <span className="ml-1.5 font-mono text-[10px] text-slate-400">
                            {entry.entityId.slice(0, 8)}
                          </span>
                        </td>
                        <td className="px-4 py-3 font-mono text-[10px] text-slate-500">
                          {entry.correlationId ?? '—'}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <div className="flex items-center justify-between border-t border-slate-200 bg-slate-50 px-4 py-3 text-xs text-slate-600">
                <span>
                  Page {audit.page + 1} of {Math.max(1, audit.totalPages)} ({audit.totalElements}{' '}
                  entries)
                </span>
                <div className="flex gap-2">
                  <Button
                    size="sm"
                    variant="secondary"
                    disabled={audit.page === 0}
                    onClick={() => setPage((p) => Math.max(0, p - 1))}
                  >
                    Previous
                  </Button>
                  <Button
                    size="sm"
                    variant="secondary"
                    disabled={audit.page + 1 >= audit.totalPages}
                    onClick={() => setPage((p) => p + 1)}
                  >
                    Next
                  </Button>
                </div>
              </div>
            </Card>
          )}
        </div>
      )}
    </div>
  );
}
