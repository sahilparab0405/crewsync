import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../App';
import { apiRequest, getAccessToken, setAccessToken } from '../api/client';
import { AuthProvider } from '../auth/AuthContext';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('Authentication, token handling, and role-based routes', () => {
  beforeEach(() => {
    setAccessToken(null);
    vi.restoreAllMocks();
  });

  it('validates login form and shows RFC 9457 error on invalid credentials', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.includes('/api/v1/auth/refresh')) return jsonResponse({}, 401);
      if (url.includes('/api/v1/auth/login')) {
        return jsonResponse(
          {
            code: 'INVALID_CREDENTIALS',
            detail: 'Email or password is incorrect.',
            correlationId: 'cid-abc',
          },
          401,
        );
      }
      return jsonResponse({});
    });

    const user = userEvent.setup();
    render(
      <MemoryRouter initialEntries={['/login']}>
        <AuthProvider>
          <AppRoutes />
        </AuthProvider>
      </MemoryRouter>,
    );

    const submit = await screen.findByRole('button', { name: /sign in/i });
    await user.click(submit);
    expect(await screen.findByText(/enter a valid email address/i)).toBeInTheDocument();

    await user.type(screen.getByLabelText(/email address/i), 'manager@harbourhearth.demo');
    await user.type(screen.getByLabelText(/password/i), 'wrong');
    await user.click(submit);

    expect(await screen.findByText(/email or password is incorrect/i)).toBeInTheDocument();
    expect(screen.getByText(/cid-abc/)).toBeInTheDocument();
    expect(localStorage.length).toBe(0);
    expect(getAccessToken()).toBeNull();
    expect(fetchMock).toHaveBeenCalled();
  });

  it('keeps access token strictly in memory and blocks EMPLOYEE from manager routes', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.includes('/api/v1/auth/refresh')) {
        return jsonResponse({
          accessToken: 'jwt-emp-token',
          user: {
            id: 'u-emp',
            email: 'rohan@harbourhearth.demo',
            fullName: 'Rohan Kapoor',
            role: 'EMPLOYEE',
            employeeId: 'e-rohan',
          },
        });
      }
      if (url.includes('/api/v1/consent-requests/mine')) {
        return jsonResponse([]);
      }
      return jsonResponse([]);
    });

    render(
      <MemoryRouter initialEntries={['/absences']}>
        <AuthProvider>
          <AppRoutes />
        </AuthProvider>
      </MemoryRouter>,
    );

    // Redirected away from manager /absences to employee /my-requests
    expect(await screen.findByRole('heading', { name: /my requests/i })).toBeInTheDocument();
    expect(screen.queryByText(/absences & recovery/i)).not.toBeInTheDocument();
    expect(getAccessToken()).toBe('jwt-emp-token');
    expect(localStorage.getItem('accessToken')).toBeNull();
    expect(localStorage.getItem('refreshToken')).toBeNull();
  });

  it('retries a 401 request once via silent HttpOnly cookie refresh', async () => {
    let settingsCalls = 0;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.includes('/api/v1/settings')) {
        settingsCalls++;
        if (settingsCalls === 1) return jsonResponse({ code: 'UNAUTHENTICATED' }, 401);
        return jsonResponse({ restaurantName: 'Harbour Hearth Bistro' });
      }
      if (url.includes('/api/v1/auth/refresh')) {
        return jsonResponse({
          accessToken: 'refreshed-jwt',
          user: {
            id: 'u-mgr',
            email: 'manager@harbourhearth.demo',
            fullName: 'Manager',
            role: 'MANAGER',
            employeeId: null,
          },
        });
      }
      return jsonResponse({});
    });

    const data = await apiRequest<{ restaurantName: string }>('/api/v1/settings');
    await waitFor(() => expect(data.restaurantName).toBe('Harbour Hearth Bistro'));
    expect(settingsCalls).toBe(2);
    expect(getAccessToken()).toBe('refreshed-jwt');
  });

  it('supports one-click Manager demo login with read-only banner and 3 scenario links', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.includes('/api/v1/auth/refresh')) return jsonResponse({}, 401);
      if (url.includes('/api/v1/auth/demo-login') && init?.method === 'POST') {
        expect(JSON.parse(String(init.body))).toEqual({ role: 'MANAGER' });
        return jsonResponse({
          accessToken: 'demo-mgr-jwt',
          demoReadOnly: true,
          user: {
            id: 'u-mgr',
            email: 'manager@harbourhearth.demo',
            fullName: 'Harbour Hearth Manager',
            role: 'MANAGER',
            employeeId: null,
          },
        });
      }
      if (url.includes('/api/v1/fairness/summary')) return jsonResponse({ employees: [] });
      if (url.includes('/api/v1/settings')) {
        return jsonResponse({
          restaurantName: 'Harbour Hearth Bistro',
          timezone: 'Asia/Kolkata',
          minRestMinutes: 600,
          maxDailyMinutes: 540,
          maxWeeklyMinutes: 2880,
          overtimeThresholdWeeklyMinutes: 2400,
          fairnessLookbackDays: 14,
          maxChainDepth: 2,
          consentTimeoutMinutes: 120,
          updatedAt: '2026-12-21T00:00:00Z',
        });
      }
      return jsonResponse([]);
    });

    const user = userEvent.setup();
    render(
      <MemoryRouter initialEntries={['/login']}>
        <AuthProvider>
          <AppRoutes />
        </AuthProvider>
      </MemoryRouter>,
    );

    const btn = await screen.findByRole('button', { name: /try manager demo/i });
    await user.click(btn);

    expect(await screen.findByRole('heading', { name: /operations overview/i })).toBeInTheDocument();
    expect(screen.getByText(/public demo \(read-only\)/i)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /direct cover/i })).toHaveAttribute(
      'href',
      '/absences/05035fed-3b2f-48a5-9c04-c569fa11f05c/recovery?runId=8a32df2e-e3ab-4ed8-b3d4-39420361c339',
    );
    expect(screen.getByRole('link', { name: /two-step cascade/i })).toHaveAttribute(
      'href',
      '/absences/1ed47ebb-2d5f-41d2-931a-90eb217fd706/recovery?runId=96bed449-13a1-40bb-83a9-7a2c527d5c1b',
    );
    expect(screen.getByRole('link', { name: /honest infeasible/i })).toHaveAttribute(
      'href',
      '/absences/37bf61d4-1c5d-48a4-a5bd-93a984bb7467/recovery?runId=26ab3041-ae03-486a-82d7-7c5b23c13c09',
    );
    expect(fetchMock).toHaveBeenCalled();
  });

  it('supports one-click Employee demo login and shows read-only banner', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.includes('/api/v1/auth/refresh')) return jsonResponse({}, 401);
      if (url.includes('/api/v1/auth/demo-login') && init?.method === 'POST') {
        expect(JSON.parse(String(init.body))).toEqual({ role: 'EMPLOYEE' });
        return jsonResponse({
          accessToken: 'demo-emp-jwt',
          demoReadOnly: true,
          user: {
            id: 'u-emp',
            email: 'rohan@harbourhearth.demo',
            fullName: 'Rohan Kapoor',
            role: 'EMPLOYEE',
            employeeId: 'e-rohan',
          },
        });
      }
      if (url.includes('/api/v1/consent-requests/mine')) return jsonResponse([]);
      return jsonResponse([]);
    });

    const user = userEvent.setup();
    render(
      <MemoryRouter initialEntries={['/login']}>
        <AuthProvider>
          <AppRoutes />
        </AuthProvider>
      </MemoryRouter>,
    );

    const btn = await screen.findByRole('button', { name: /try employee demo/i });
    await user.click(btn);

    expect(await screen.findByRole('heading', { name: /my requests/i })).toBeInTheDocument();
    expect(screen.getByText(/public demo \(read-only\)/i)).toBeInTheDocument();
  });
});
