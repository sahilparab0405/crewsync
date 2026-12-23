import {
  AlertCircle,
  CalendarDays,
  CalendarClock,
  ClipboardCheck,
  Info,
  LayoutDashboard,
  Loader2,
  LogOut,
  Menu,
  Settings,
  ShieldCheck,
  Users,
  X,
} from 'lucide-react';
import { useState, type ReactNode } from 'react';
import { NavLink, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';

interface NavItem {
  to: string;
  label: string;
  icon: ReactNode;
  end?: boolean;
}

const MANAGER_NAV: NavItem[] = [
  { to: '/', label: 'Overview', icon: <LayoutDashboard className="h-4 w-4" />, end: true },
  { to: '/schedule', label: 'Schedule', icon: <CalendarDays className="h-4 w-4" /> },
  { to: '/absences', label: 'Absences & Recovery', icon: <AlertCircle className="h-4 w-4" /> },
  { to: '/team', label: 'Team & Fairness', icon: <Users className="h-4 w-4" /> },
  { to: '/settings', label: 'Audit & Rules', icon: <Settings className="h-4 w-4" /> },
];

const EMPLOYEE_NAV: NavItem[] = [
  { to: '/my-requests', label: 'My Requests', icon: <ClipboardCheck className="h-4 w-4" /> },
  { to: '/my-schedule', label: 'My Schedule', icon: <CalendarDays className="h-4 w-4" /> },
  { to: '/my-availability', label: 'My Availability', icon: <CalendarClock className="h-4 w-4" /> },
];

export function AppLayout({ children }: { children: ReactNode }) {
  const { user, logout, isSlowServer, demoReadOnly } = useAuth();
  const navigate = useNavigate();
  const [mobileOpen, setMobileOpen] = useState(false);

  const navItems = user?.role === 'MANAGER' ? MANAGER_NAV : EMPLOYEE_NAV;

  const handleLogout = async () => {
    await logout();
    navigate('/login');
  };

  const renderNavLinks = (onNavigate?: () => void) => (
    <nav className="flex-1 space-y-1 px-3 py-4" aria-label="Main navigation">
      {navItems.map((item) => (
        <NavLink
          key={item.to}
          to={item.to}
          end={item.end}
          onClick={onNavigate}
          className={({ isActive }) =>
            `flex items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium transition-colors ${
              isActive
                ? 'bg-brand-600/20 text-brand-200 ring-1 ring-inset ring-brand-500/30'
                : 'text-slate-300 hover:bg-slate-800 hover:text-white'
            }`
          }
        >
          {item.icon}
          <span>{item.label}</span>
        </NavLink>
      ))}
    </nav>
  );

  return (
    <div className="min-h-screen bg-slate-50 lg:flex">
      {/* Desktop Sidebar */}
      <aside className="hidden lg:sticky lg:top-0 lg:flex lg:h-screen lg:w-64 lg:shrink-0 lg:flex-col lg:bg-slate-900 lg:text-white">
        <div className="flex items-center gap-2.5 border-b border-slate-800 px-5 py-4">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-brand-600 text-white">
            <ShieldCheck className="h-5 w-5" />
          </div>
          <div>
            <p className="text-sm font-semibold tracking-tight">CrewSync</p>
            <p className="text-[11px] text-slate-400">Harbour Hearth Bistro</p>
          </div>
        </div>

        {renderNavLinks()}

        <div className="border-t border-slate-800 p-4">
          <div className="mb-3 rounded-lg bg-slate-800/70 px-3 py-2.5">
            <p className="truncate text-sm font-medium text-white">{user?.fullName}</p>
            <p className="truncate text-xs text-slate-400">{user?.email}</p>
            <span className="mt-1.5 inline-block rounded bg-brand-500/20 px-1.5 py-0.5 text-[10px] font-semibold uppercase tracking-wide text-brand-200">
              {user?.role}
            </span>
          </div>
          <button
            type="button"
            onClick={handleLogout}
            className="flex w-full items-center justify-center gap-2 rounded-lg border border-slate-700 px-3 py-2 text-xs font-medium text-slate-200 transition-colors hover:bg-slate-800"
          >
            <LogOut className="h-3.5 w-3.5" />
            Sign out
          </button>
        </div>
      </aside>

      {/* Mobile Header */}
      <header className="sticky top-0 z-30 flex items-center justify-between border-b border-slate-800 bg-slate-900 px-4 py-3 text-white lg:hidden">
        <div className="flex items-center gap-2">
          <div className="flex h-7 w-7 items-center justify-center rounded-md bg-brand-600">
            <ShieldCheck className="h-4 w-4" />
          </div>
          <div>
            <p className="text-sm font-semibold leading-tight">CrewSync</p>
            <p className="text-[10px] leading-tight text-slate-400">Harbour Hearth Bistro</p>
          </div>
        </div>
        <button
          type="button"
          onClick={() => setMobileOpen((prev) => !prev)}
          aria-label="Toggle navigation menu"
          className="rounded-lg p-1.5 text-slate-300 hover:bg-slate-800 hover:text-white"
        >
          {mobileOpen ? <X className="h-5 w-5" /> : <Menu className="h-5 w-5" />}
        </button>
      </header>

      {/* Mobile Drawer */}
      {mobileOpen && (
        <div className="fixed inset-0 z-40 flex lg:hidden">
          <div className="flex w-72 flex-col bg-slate-900 text-white shadow-xl">
            <div className="flex items-center justify-between border-b border-slate-800 px-5 py-4">
              <span className="text-sm font-semibold">Navigation</span>
              <button
                type="button"
                onClick={() => setMobileOpen(false)}
                aria-label="Close menu"
                className="rounded p-1 text-slate-400 hover:text-white"
              >
                <X className="h-5 w-5" />
              </button>
            </div>
            {renderNavLinks(() => setMobileOpen(false))}
            <div className="border-t border-slate-800 p-4">
              <p className="text-sm font-medium">{user?.fullName}</p>
              <p className="mb-3 text-xs text-slate-400">{user?.role}</p>
              <button
                type="button"
                onClick={handleLogout}
                className="flex w-full items-center justify-center gap-2 rounded-lg border border-slate-700 px-3 py-2 text-xs font-medium text-slate-200 hover:bg-slate-800"
              >
                <LogOut className="h-3.5 w-3.5" />
                Sign out
              </button>
            </div>
          </div>
          <div
            className="flex-1 bg-slate-900/50"
            onClick={() => setMobileOpen(false)}
            aria-hidden="true"
          />
        </div>
      )}

      {/* Main Content */}
      <div className="flex min-w-0 flex-1 flex-col">
        {demoReadOnly && (
          <div
            role="note"
            className="flex items-center justify-center gap-2 border-b border-brand-200 bg-brand-50 px-4 py-2 text-center text-xs text-brand-900"
          >
            <Info className="h-3.5 w-3.5 shrink-0 text-brand-700" />
            <span>
              <strong>Public demo (read-only)</strong> — Explore the seeded Harbour Hearth Bistro scenarios freely. Write actions are disabled so every visitor sees consistent data.
            </span>
          </div>
        )}
        {isSlowServer && (
          <div
            role="status"
            className="flex items-center justify-center gap-2 border-b border-amber-200 bg-amber-50 px-4 py-2 text-xs font-medium text-amber-900"
          >
            <Loader2 className="h-3.5 w-3.5 animate-spin" />
            Waking up the CrewSync server (free-tier cold starts can take up to ~60s)...
          </div>
        )}
        <main className="mx-auto w-full max-w-7xl flex-1 px-4 py-6 sm:px-6 lg:px-8">
          {children}
        </main>
        <footer className="border-t border-slate-200 bg-white px-4 py-3 text-center text-[11px] text-slate-500 sm:px-6">
          CrewSync V3 · Demo workspace: <strong>Harbour Hearth Bistro</strong> (Asia/Kolkata) ·
          Configurable demo rules (9h daily / 48h weekly hard cap / 10h min rest / 40h OT) are fictional demonstration constraints, not legal advice.
        </footer>
      </div>
    </div>
  );
}
