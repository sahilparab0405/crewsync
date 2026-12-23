import { Loader2 } from 'lucide-react';
import type { ReactNode } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { AuthProvider, useAuth } from './auth/AuthContext';
import { AppLayout } from './components/AppLayout';
import { LoginPage } from './pages/LoginPage';
import { MyAvailabilityPage } from './pages/employee/MyAvailabilityPage';
import { MyRequestsPage } from './pages/employee/MyRequestsPage';
import { MySchedulePage } from './pages/employee/MySchedulePage';
import { AbsencesPage } from './pages/manager/AbsencesPage';
import { OverviewPage } from './pages/manager/OverviewPage';
import { RecoveryPage } from './pages/manager/RecoveryPage';
import { SchedulePage } from './pages/manager/SchedulePage';
import { SettingsPage } from './pages/manager/SettingsPage';
import { TeamPage } from './pages/manager/TeamPage';
import type { Role } from './types/api';

function RequireAuth({ roles, children }: { roles?: Role[]; children: ReactNode }) {
  const { user, loading, isSlowServer } = useAuth();

  if (loading) {
    return (
      <div className="flex min-h-screen flex-col items-center justify-center gap-3 bg-slate-50 text-slate-600">
        <Loader2 className="h-6 w-6 animate-spin text-brand-700" />
        <p className="text-sm font-medium">
          {isSlowServer ? 'Waking up CrewSync server...' : 'Checking session...'}
        </p>
      </div>
    );
  }

  if (!user) {
    return <Navigate to="/login" replace />;
  }

  if (roles && !roles.includes(user.role)) {
    return <Navigate to={user.role === 'MANAGER' ? '/' : '/my-requests'} replace />;
  }

  return <AppLayout>{children}</AppLayout>;
}

export function AppRoutes() {
  const { user, loading } = useAuth();

  return (
    <Routes>
      <Route
        path="/login"
        element={
          !loading && user ? (
            <Navigate to={user.role === 'MANAGER' ? '/' : '/my-requests'} replace />
          ) : (
            <LoginPage />
          )
        }
      />

      {/* Manager workspace */}
      <Route
        path="/"
        element={
          <RequireAuth roles={['MANAGER']}>
            <OverviewPage />
          </RequireAuth>
        }
      />
      <Route
        path="/schedule"
        element={
          <RequireAuth roles={['MANAGER']}>
            <SchedulePage />
          </RequireAuth>
        }
      />
      <Route
        path="/absences"
        element={
          <RequireAuth roles={['MANAGER']}>
            <AbsencesPage />
          </RequireAuth>
        }
      />
      <Route
        path="/absences/:id/recovery"
        element={
          <RequireAuth roles={['MANAGER']}>
            <RecoveryPage />
          </RequireAuth>
        }
      />
      <Route
        path="/team"
        element={
          <RequireAuth roles={['MANAGER']}>
            <TeamPage />
          </RequireAuth>
        }
      />
      <Route
        path="/settings"
        element={
          <RequireAuth roles={['MANAGER']}>
            <SettingsPage />
          </RequireAuth>
        }
      />

      {/* Employee portal */}
      <Route
        path="/my-requests"
        element={
          <RequireAuth roles={['EMPLOYEE']}>
            <MyRequestsPage />
          </RequireAuth>
        }
      />
      <Route
        path="/my-schedule"
        element={
          <RequireAuth roles={['EMPLOYEE']}>
            <MySchedulePage />
          </RequireAuth>
        }
      />
      <Route
        path="/my-availability"
        element={
          <RequireAuth roles={['EMPLOYEE']}>
            <MyAvailabilityPage />
          </RequireAuth>
        }
      />

      <Route path="*" element={<Navigate to="/login" replace />} />
    </Routes>
  );
}

export default function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <AppRoutes />
      </AuthProvider>
    </BrowserRouter>
  );
}
