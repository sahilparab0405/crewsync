import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { attemptSilentRefresh, registerAuthHandlers, setAccessToken } from '../api/client';
import { authApi } from '../api/services';
import type { LoginRequest, Role, UserSummary } from '../types/api';

interface AuthContextValue {
  user: UserSummary | null;
  loading: boolean;
  isSlowServer: boolean;
  demoReadOnly: boolean;
  login: (credentials: LoginRequest) => Promise<UserSummary>;
  demoLogin: (role: Role) => Promise<UserSummary>;
  logout: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserSummary | null>(null);
  const [loading, setLoading] = useState(true);
  const [isSlowServer, setIsSlowServer] = useState(false);
  const [demoReadOnly, setDemoReadOnly] = useState(false);

  useEffect(() => {
    registerAuthHandlers({
      onExpired: () => {
        setAccessToken(null);
        setUser(null);
        setDemoReadOnly(false);
      },
      onSlow: (slow) => setIsSlowServer(slow),
    });

    let active = true;
    (async () => {
      const slowTimer = setTimeout(() => {
        if (active) setIsSlowServer(true);
      }, 3000);
      try {
        const refreshed = await attemptSilentRefresh();
        if (active && refreshed) {
          setUser(refreshed.user);
          setDemoReadOnly(Boolean(refreshed.demoReadOnly));
        }
      } finally {
        clearTimeout(slowTimer);
        if (active) {
          setIsSlowServer(false);
          setLoading(false);
        }
      }
    })();

    return () => {
      active = false;
    };
  }, []);

  const login = useCallback(async (credentials: LoginRequest): Promise<UserSummary> => {
    const response = await authApi.login(credentials);
    setAccessToken(response.accessToken);
    setUser(response.user);
    setDemoReadOnly(Boolean(response.demoReadOnly));
    return response.user;
  }, []);

  const demoLogin = useCallback(async (role: Role): Promise<UserSummary> => {
    const response = await authApi.demoLogin(role);
    setAccessToken(response.accessToken);
    setUser(response.user);
    setDemoReadOnly(Boolean(response.demoReadOnly));
    return response.user;
  }, []);

  const logout = useCallback(async () => {
    try {
      await authApi.logout();
    } catch {
      // Clear local session regardless of network errors during logout.
    } finally {
      setAccessToken(null);
      setUser(null);
      setDemoReadOnly(false);
    }
  }, []);

  return (
    <AuthContext.Provider value={{ user, loading, isSlowServer, demoReadOnly, login, demoLogin, logout }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used inside <AuthProvider>');
  }
  return ctx;
}
