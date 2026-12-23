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
});
