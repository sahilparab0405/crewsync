import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { MyRequestsPage } from '../pages/employee/MyRequestsPage';
import type { ConsentRequestSummary } from '../types/api';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const pendingConsent: ConsentRequestSummary = {
  id: 'con-1',
  planId: 'plan-1',
  employeeId: 'emp-rohan',
  employeeName: 'Rohan Kapoor',
  status: 'PENDING',
  promptSummary: 'Move from Bar Support to Grill Station Lead (Fri 17:00–23:00 IST).',
  employeeNote: null,
  requestedAt: '2026-12-25T08:00:00Z',
  expiresAt: '2026-12-25T10:00:00Z',
  respondedAt: null,
  version: 0,
  affectedChanges: [
    {
      id: 'chg-1',
      stepOrder: 1,
      changeType: 'REASSIGN_SHIFT',
      shiftId: 's2',
      shiftResponsibilityId: null,
      fromEmployeeId: 'v',
      fromEmployeeName: 'Vikram Sharma',
      toEmployeeId: 'emp-rohan',
      toEmployeeName: 'Rohan Kapoor',
      deltaMinutes: 0,
      impactReason: 'Covers Grill Station Lead [CRITICAL].',
    },
  ],
};

describe('Employee consent portal', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('accepts a pending request with optional note and updates status', async () => {
    let sentDecision: string | undefined;
    let sentNote: string | null | undefined;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.includes('/api/v1/consent-requests/con-1/respond') && init?.method === 'POST') {
        const parsed = JSON.parse(String(init.body)) as { decision: string; note: string | null };
        sentDecision = parsed.decision;
        sentNote = parsed.note;
        return jsonResponse({
          ...pendingConsent,
          status: 'ACCEPTED',
          employeeNote: parsed.note,
          respondedAt: '2026-12-25T08:10:00Z',
        });
      }
      return jsonResponse([pendingConsent]);
    });

    const user = userEvent.setup();
    render(<MyRequestsPage />);

    expect(await screen.findByText(/needs your response \(1\)/i)).toBeInTheDocument();
    await user.type(screen.getByLabelText(/optional note/i), 'Happy to help');
    await user.click(screen.getByRole('button', { name: /^accept$/i }));

    expect(await screen.findByText(/you accepted the proposed recovery change/i)).toBeInTheDocument();
    expect(sentDecision).toBe('ACCEPTED');
    expect(sentNote).toBe('Happy to help');
    expect(screen.getByText('Accepted')).toBeInTheDocument();
  });

  it('declines a pending request and displays resulting status', async () => {
    let sentDecision: string | undefined;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.includes('/api/v1/consent-requests/con-1/respond') && init?.method === 'POST') {
        const parsed = JSON.parse(String(init.body)) as { decision: string };
        sentDecision = parsed.decision;
        return jsonResponse({
          ...pendingConsent,
          status: 'DECLINED',
          respondedAt: '2026-12-25T08:12:00Z',
        });
      }
      return jsonResponse([pendingConsent]);
    });

    const user = userEvent.setup();
    render(<MyRequestsPage />);

    await screen.findByRole('button', { name: /^decline$/i });
    await user.click(screen.getByRole('button', { name: /^decline$/i }));

    expect(await screen.findByText(/you declined the proposed change/i)).toBeInTheDocument();
    expect(sentDecision).toBe('DECLINED');
    expect(screen.getByText('Declined')).toBeInTheDocument();
  });

  it('renders empty and error states clearly', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(jsonResponse([]));
    const { unmount } = render(<MyRequestsPage />);
    expect(await screen.findByText(/no recovery consent requests/i)).toBeInTheDocument();
    unmount();

    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      jsonResponse({ code: 'INTERNAL_ERROR', detail: 'Temporary server error.' }, 500),
    );
    render(<MyRequestsPage />);
    expect(await screen.findByText(/temporary server error/i)).toBeInTheDocument();
  });
});
