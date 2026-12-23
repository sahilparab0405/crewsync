import { ArrowRight, CheckCircle2, ShieldCheck, UserCheck, Users } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { Button, ErrorBanner } from '../components/ui';
import type { Role } from '../types/api';

const DEMO_EMAILS = [
  { label: 'Manager', email: 'manager@harbourhearth.demo' },
  { label: 'Rohan (Bar / Grill)', email: 'rohan@harbourhearth.demo' },
  { label: 'Neha (Bar)', email: 'neha@harbourhearth.demo' },
  { label: 'Maya (Kitchen)', email: 'maya@harbourhearth.demo' },
];

export function LoginPage() {
  const { login, demoLogin, isSlowServer } = useAuth();
  const navigate = useNavigate();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [formError, setFormError] = useState<string | null>(null);
  const [apiError, setApiError] = useState<unknown>(null);
  const [submitting, setSubmitting] = useState(false);
  const [demoLoadingRole, setDemoLoadingRole] = useState<Role | null>(null);

  const handleDemoLogin = async (role: Role) => {
    setFormError(null);
    setApiError(null);
    setDemoLoadingRole(role);
    try {
      const user = await demoLogin(role);
      navigate(user.role === 'MANAGER' ? '/' : '/my-requests', { replace: true });
    } catch (err) {
      setApiError(err);
    } finally {
      setDemoLoadingRole(null);
    }
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setFormError(null);
    setApiError(null);

    const trimmedEmail = email.trim();
    if (!trimmedEmail || !trimmedEmail.includes('@')) {
      setFormError('Enter a valid email address.');
      return;
    }
    if (!password) {
      setFormError('Enter your password.');
      return;
    }

    setSubmitting(true);
    try {
      const user = await login({ email: trimmedEmail, password });
      navigate(user.role === 'MANAGER' ? '/' : '/my-requests', { replace: true });
    } catch (err) {
      setApiError(err);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="min-h-screen bg-slate-50 lg:grid lg:grid-cols-2">
      {/* Brand / Value Column */}
      <div className="hidden flex-col justify-between bg-slate-900 p-12 text-white lg:flex">
        <div className="flex items-center gap-3">
          <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-brand-600">
            <ShieldCheck className="h-6 w-6" />
          </div>
          <div>
            <p className="text-lg font-semibold tracking-tight">CrewSync</p>
            <p className="text-xs text-slate-400">Team Operations &amp; Recovery Platform</p>
          </div>
        </div>

        <div className="max-w-md space-y-6">
          <h1 className="text-3xl font-semibold leading-tight tracking-tight">
            Recover unexpected shift absences without blind overtime or broken handoffs.
          </h1>
          <p className="text-sm leading-relaxed text-slate-300">
            Built for <strong>Harbour Hearth Bistro</strong>. Evaluate deterministic 2-step reassignment
            chains, compare fairness and overtime trade-offs, collect atomic employee consent, and
            commit only after live hard-constraint revalidation.
          </p>
          <ul className="space-y-3 text-sm text-slate-200">
            <li className="flex items-center gap-2.5">
              <CheckCircle2 className="h-4 w-4 shrink-0 text-brand-400" />
              Hard constraints (H1–H6) never overridden by soft scores
            </li>
            <li className="flex items-center gap-2.5">
              <CheckCircle2 className="h-4 w-4 shrink-0 text-brand-400" />
              Strict opt-in availability — never assumed as consent
            </li>
            <li className="flex items-center gap-2.5">
              <CheckCircle2 className="h-4 w-4 shrink-0 text-brand-400" />
              Honest INFEASIBLE diagnostics when no compliant plan exists
            </li>
          </ul>
        </div>

        <p className="text-xs text-slate-400">
          Demo timezone: Asia/Kolkata · Configurable demo rules (9h daily / 48h weekly hard cap /
          10h min rest / 40h OT threshold).
        </p>
      </div>

      {/* Form Column */}
      <div className="flex items-center justify-center p-6 sm:p-12">
        <div className="w-full max-w-md space-y-6">
          <div className="flex items-center gap-2.5 lg:hidden">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-brand-700 text-white">
              <ShieldCheck className="h-5 w-5" />
            </div>
            <div>
              <p className="text-base font-semibold text-slate-900">CrewSync</p>
              <p className="text-xs text-slate-500">Harbour Hearth Bistro</p>
            </div>
          </div>

          <div>
            <h2 className="text-2xl font-semibold tracking-tight text-slate-900">Sign in</h2>
            <p className="mt-1 text-sm text-slate-600">
              Use your restaurant account to access recovery planning or your consent requests.
            </p>
          </div>

          {isSlowServer && (
            <div className="rounded-lg border border-amber-200 bg-amber-50 px-3.5 py-2.5 text-xs text-amber-900">
              Server is waking up — please wait a moment and try again if needed.
            </div>
          )}

          <ErrorBanner error={apiError} onDismiss={() => setApiError(null)} />
          {formError && (
            <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-sm text-rose-800">
              {formError}
            </div>
          )}

          {/* One-Click Public Recruiter Demo Entry */}
          <div className="space-y-2.5 rounded-2xl border border-brand-200 bg-brand-50/50 p-4">
            <div className="flex items-center justify-between gap-2">
              <p className="text-xs font-semibold uppercase tracking-wide text-brand-800">
                Interactive Public Demo (Read-Only)
              </p>
              <span className="rounded bg-white px-1.5 py-0.5 text-[10px] font-medium text-brand-700 ring-1 ring-inset ring-brand-200">
                No password required
              </span>
            </div>
            <div className="grid gap-2.5 sm:grid-cols-2">
              <button
                type="button"
                disabled={submitting || demoLoadingRole !== null}
                onClick={() => handleDemoLogin('MANAGER')}
                className="flex flex-col gap-1 rounded-xl border border-brand-200 bg-white p-3 text-left transition-colors hover:border-brand-500 hover:bg-brand-50 disabled:cursor-not-allowed disabled:opacity-60"
              >
                <span className="flex items-center gap-1.5 text-sm font-semibold text-slate-900">
                  <Users className="h-4 w-4 text-brand-700" />
                  {demoLoadingRole === 'MANAGER' ? 'Signing in...' : 'Try Manager Demo'}
                </span>
                <span className="text-[11px] leading-snug text-slate-600">
                  Explore overview, schedule, fairness ledger, and all 3 recovery scenarios.
                </span>
              </button>
              <button
                type="button"
                disabled={submitting || demoLoadingRole !== null}
                onClick={() => handleDemoLogin('EMPLOYEE')}
                className="flex flex-col gap-1 rounded-xl border border-brand-200 bg-white p-3 text-left transition-colors hover:border-brand-500 hover:bg-brand-50 disabled:cursor-not-allowed disabled:opacity-60"
              >
                <span className="flex items-center gap-1.5 text-sm font-semibold text-slate-900">
                  <UserCheck className="h-4 w-4 text-brand-700" />
                  {demoLoadingRole === 'EMPLOYEE' ? 'Signing in...' : 'Try Employee Demo'}
                </span>
                <span className="text-[11px] leading-snug text-slate-600">
                  View Rohan Kapoor&apos;s recovered shift, availability rules, and consent history.
                </span>
              </button>
            </div>
          </div>

          <div className="flex items-center gap-3 text-[11px] font-medium uppercase tracking-wide text-slate-400">
            <span className="h-px flex-1 bg-slate-200" />
            or sign in with email
            <span className="h-px flex-1 bg-slate-200" />
          </div>

          <form onSubmit={handleSubmit} className="space-y-4 rounded-2xl border border-slate-200 bg-white p-6 shadow-xs" noValidate>
            <div>
              <label htmlFor="email" className="mb-1.5 block text-sm font-medium text-slate-700">
                Email address
              </label>
              <input
                id="email"
                name="email"
                type="email"
                autoComplete="email"
                required
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="manager@harbourhearth.demo"
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 shadow-xs focus:border-brand-600 focus:outline-none focus:ring-2 focus:ring-brand-600/20"
              />
            </div>

            <div>
              <label htmlFor="password" className="mb-1.5 block text-sm font-medium text-slate-700">
                Password
              </label>
              <input
                id="password"
                name="password"
                type="password"
                autoComplete="current-password"
                required
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="Enter your password"
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 shadow-xs focus:border-brand-600 focus:outline-none focus:ring-2 focus:ring-brand-600/20"
              />
            </div>

            <Button type="submit" size="lg" loading={submitting} className="w-full">
              Sign in
              <ArrowRight className="h-4 w-4" />
            </Button>
          </form>

          <div className="rounded-xl border border-slate-200 bg-white p-4">
            <p className="mb-2 text-xs font-medium text-slate-600">
              Seeded demo emails (enter password configured in your environment):
            </p>
            <div className="grid gap-1.5 sm:grid-cols-2">
              {DEMO_EMAILS.map((item) => (
                <button
                  key={item.email}
                  type="button"
                  onClick={() => setEmail(item.email)}
                  className="rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-1.5 text-left text-xs transition-colors hover:border-brand-300 hover:bg-brand-50"
                >
                  <span className="block font-medium text-slate-800">{item.label}</span>
                  <span className="block truncate text-[11px] text-slate-500">{item.email}</span>
                </button>
              ))}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
