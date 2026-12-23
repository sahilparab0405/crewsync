import type { AuthResponse, ProblemDetail } from '../types/api';

/**
 * Structured API error parsed from backend RFC 9457 ProblemDetail responses.
 */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly correlationId?: string;
  readonly fieldErrors: { field: string; message: string }[];

  constructor(status: number, problem?: ProblemDetail, fallbackMessage?: string) {
    super(problem?.detail ?? problem?.title ?? fallbackMessage ?? `Request failed (${status})`);
    this.name = 'ApiError';
    this.status = status;
    this.code = problem?.code ?? `HTTP_${status}`;
    this.correlationId = problem?.correlationId;
    this.fieldErrors = problem?.fieldErrors ?? [];
  }
}

// Access token lives STRICTLY in memory — never in localStorage or sessionStorage.
// Refresh token lives STRICTLY in the backend's HttpOnly; SameSite=Lax cookie.
let accessToken: string | null = null;
let refreshPromise: Promise<AuthResponse | null> | null = null;
let onSessionExpired: (() => void) | null = null;
let onSlowResponse: ((slow: boolean) => void) | null = null;

export function setAccessToken(token: string | null): void {
  accessToken = token;
}

export function getAccessToken(): string | null {
  return accessToken;
}

export function registerAuthHandlers(handlers: {
  onExpired: () => void;
  onSlow?: (slow: boolean) => void;
}): void {
  onSessionExpired = handlers.onExpired;
  onSlowResponse = handlers.onSlow ?? null;
}

async function parseProblem(response: Response): Promise<ProblemDetail | undefined> {
  const ct = response.headers.get('content-type') ?? '';
  if (ct.includes('json')) {
    try {
      return (await response.json()) as ProblemDetail;
    } catch {
      return undefined;
    }
  }
  return undefined;
}

/**
 * Single-flight refresh using the HttpOnly refresh cookie.
 */
export async function attemptSilentRefresh(): Promise<AuthResponse | null> {
  if (refreshPromise) {
    return refreshPromise;
  }
  refreshPromise = (async () => {
    try {
      const response = await fetch('/api/v1/auth/refresh', {
        method: 'POST',
        credentials: 'include',
        headers: { Accept: 'application/json' },
      });
      if (!response.ok) {
        accessToken = null;
        return null;
      }
      const data = (await response.json()) as AuthResponse;
      accessToken = data.accessToken;
      return data;
    } catch {
      return null;
    } finally {
      refreshPromise = null;
    }
  })();
  return refreshPromise;
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  skipAuthRetry?: boolean;
  skipAuthHeader?: boolean;
}

export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const method = options.method ?? 'GET';
  const headers: Record<string, string> = {
    Accept: 'application/json',
  };
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  if (!options.skipAuthHeader && accessToken) {
    headers['Authorization'] = `Bearer ${accessToken}`;
  }

  let slowTimer: ReturnType<typeof setTimeout> | null = null;
  if (onSlowResponse) {
    slowTimer = setTimeout(() => onSlowResponse?.(true), 3000);
  }

  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers,
      credentials: 'include',
      body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
    });
  } catch {
    if (slowTimer) clearTimeout(slowTimer);
    onSlowResponse?.(false);
    throw new ApiError(0, {
      code: 'NETWORK_ERROR',
      detail: 'Unable to reach the CrewSync server. Check that the backend is running.',
    });
  } finally {
    if (slowTimer) clearTimeout(slowTimer);
    onSlowResponse?.(false);
  }

  if (
    response.status === 401 &&
    !options.skipAuthRetry &&
    !path.includes('/auth/login') &&
    !path.includes('/auth/demo-login')
  ) {
    const refreshed = await attemptSilentRefresh();
    if (refreshed) {
      return apiRequest<T>(path, { ...options, skipAuthRetry: true });
    }
    onSessionExpired?.();
  }

  if (!response.ok) {
    const problem = await parseProblem(response);
    throw new ApiError(response.status, problem);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}
