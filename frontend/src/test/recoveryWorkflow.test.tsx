import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AbsencesPage } from '../pages/manager/AbsencesPage';
import { RecoveryPage } from '../pages/manager/RecoveryPage';
import { SettingsPage } from '../pages/manager/SettingsPage';
import type { AbsenceResponse, RecoveryRunResponse } from '../types/api';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const sampleAbsence: AbsenceResponse = {
  id: 'abs-1',
  shiftId: 'shift-1',
  shiftDepartment: 'KITCHEN',
  shiftDate: '2026-12-25',
  shiftStartAt: '2026-12-25T11:30:00Z',
  shiftEndAt: '2026-12-25T17:30:00Z',
  employeeId: 'emp-vikram',
  employeeName: 'Vikram Sharma',
  reasonNotes: 'Fever before dinner service',
  status: 'OPTIONS_READY',
  reportedByUserId: 'u-mgr',
  resolvedPlanId: null,
  outcomeStatus: null,
  outcomeNotes: null,
  version: 0,
  createdAt: '2026-12-25T08:00:00Z',
  updatedAt: '2026-12-25T08:00:00Z',
};

const feasibleRun: RecoveryRunResponse = {
  runId: 'run-1',
  absenceId: 'abs-1',
  status: 'FEASIBLE_PLANS_FOUND',
  engineVersion: '1.0.0',
  maxChainDepth: 2,
  evaluatedNodes: 18,
  durationMs: 4,
  baseScheduleSnapshotHash: 'abcdef1234567890'.repeat(4),
  createdAt: '2026-12-25T08:05:00Z',
  diagnostics: { gaps: [], truncatedBySafetyGuard: false, provenInfeasible: false },
  plans: [
    {
      planId: 'plan-1',
      rankOrder: 1,
      planType: 'TWO_STEP_CASCADE',
      totalPenalty: 81.95,
      scoreBreakdown: { overtimePenalty: 0, perturbationPenalty: 65, fairnessPenalty: 16.95 },
      overtimeMinutesAdded: 0,
      employeesAffectedCount: 2,
      changesCount: 2,
      uncoveredDutiesCount: 0,
      approvalStatus: 'DRAFT',
      badgeLabel: 'Recommended Balance',
      explanationSummary: '2-step cascade avoids 240 min overtime on Maya.',
      baseScheduleSnapshotHash: 'abcdef1234567890'.repeat(4),
      approvedByUserId: null,
      approvedAt: null,
      version: 0,
      changes: [
        {
          id: 'c1',
          stepOrder: 1,
          changeType: 'REASSIGN_SHIFT',
          shiftId: 's1',
          shiftResponsibilityId: null,
          fromEmployeeId: 'v',
          fromEmployeeName: 'Vikram Sharma',
          toEmployeeId: 'r',
          toEmployeeName: 'Rohan Kapoor',
          deltaMinutes: 0,
          impactReason: 'Covers Grill Station Lead [CRITICAL].',
        },
        {
          id: 'c2',
          stepOrder: 2,
          changeType: 'ASSIGN_SHIFT',
          shiftId: 's2',
          shiftResponsibilityId: null,
          fromEmployeeId: 'r',
          fromEmployeeName: 'Rohan Kapoor',
          toEmployeeId: 'n',
          toEmployeeName: 'Neha Patel',
          deltaMinutes: 360,
          impactReason: 'Backfills Bar Support with 0 OT.',
        },
      ],
    },
    {
      planId: 'plan-2',
      rankOrder: 2,
      planType: 'DIRECT_REPLACEMENT',
      totalPenalty: 257.61,
      scoreBreakdown: { overtimePenalty: 240, perturbationPenalty: 0, fairnessPenalty: 17.61 },
      overtimeMinutesAdded: 240,
      employeesAffectedCount: 1,
      changesCount: 1,
      uncoveredDutiesCount: 0,
      approvalStatus: 'DRAFT',
      badgeLabel: 'Fewest Changes',
      explanationSummary: 'Assigns Maya directly (44h <= 48h cap, +240m OT).',
      baseScheduleSnapshotHash: 'abcdef1234567890'.repeat(4),
      approvedByUserId: null,
      approvedAt: null,
      version: 0,
      changes: [
        {
          id: 'c3',
          stepOrder: 1,
          changeType: 'ASSIGN_SHIFT',
          shiftId: 's1',
          shiftResponsibilityId: null,
          fromEmployeeId: 'v',
          fromEmployeeName: 'Vikram Sharma',
          toEmployeeId: 'm',
          toEmployeeName: 'Maya Rao',
          deltaMinutes: 360,
          impactReason: 'Covers Grill Station Lead with +240m OT.',
        },
      ],
    },
  ],
};

describe('Manager absence & recovery comparison flows', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    sessionStorage.clear();
  });

  it('shows empty state and submits a pre-shift absence report', async () => {
    let reported = false;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.includes('/api/v1/absences') && init?.method === 'POST') {
        reported = true;
        return jsonResponse(sampleAbsence, 201);
      }
      if (url.includes('/api/v1/absences/abs-1')) return jsonResponse(sampleAbsence);
      if (url.includes('/api/v1/absences')) return jsonResponse([]);
      if (url.includes('/api/v1/shifts')) {
        return jsonResponse([
          {
            id: 'shift-1',
            department: 'KITCHEN',
            shiftDate: '2026-12-25',
            startAt: '2026-12-25T11:30:00Z',
            endAt: '2026-12-25T17:30:00Z',
            assignedEmployeeId: 'emp-vikram',
            assignedEmployeeName: 'Vikram Sharma',
            status: 'SCHEDULED',
            isPeakShift: true,
            version: 0,
            createdAt: '2026-12-21T00:00:00Z',
            updatedAt: '2026-12-21T00:00:00Z',
            responsibilities: [],
          },
        ]);
      }
      return jsonResponse({});
    });

    const user = userEvent.setup();
    render(
      <MemoryRouter initialEntries={['/absences']}>
        <Routes>
          <Route path="/absences" element={<AbsencesPage />} />
          <Route path="/absences/:id/recovery" element={<RecoveryPage />} />
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByText(/no absences reported yet/i)).toBeInTheDocument();
    await user.click(screen.getAllByRole('button', { name: /report pre-shift absence/i })[0]);
    await user.selectOptions(screen.getByLabelText(/affected scheduled shift/i), 'shift-1');
    await user.click(screen.getByRole('button', { name: /^report absence$/i }));

    await waitFor(() => expect(reported).toBe(true));
    expect(await screen.findByText(/Recovery: Vikram Sharma absent/i)).toBeInTheDocument();
  });

  it('compares plans, expands score breakdown, and requests employee consent', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.includes('/api/v1/absences/abs-1/recovery-runs') && init?.method === 'POST') {
        return jsonResponse(feasibleRun, 201);
      }
      if (url.includes('/api/v1/recovery-plans/plan-1/select') && init?.method === 'POST') {
        return jsonResponse({
          planId: 'plan-1',
          approvalStatus: 'SELECTED_FOR_CONSENT',
          absenceStatus: 'AWAITING_CONSENT',
          version: 1,
          consentRequests: [
            {
              id: 'con-1',
              planId: 'plan-1',
              employeeId: 'r',
              employeeName: 'Rohan Kapoor',
              status: 'PENDING',
              promptSummary: 'Move to Grill',
              employeeNote: null,
              requestedAt: '2026-12-25T08:06:00Z',
              expiresAt: '2026-12-25T10:06:00Z',
              respondedAt: null,
              version: 0,
              affectedChanges: [],
            },
          ],
        });
      }
      if (url.includes('/api/v1/recovery-runs/run-1')) {
        return jsonResponse({
          ...feasibleRun,
          plans: feasibleRun.plans.map((p) =>
            p.planId === 'plan-1' ? { ...p, approvalStatus: 'SELECTED_FOR_CONSENT' } : p,
          ),
        });
      }
      if (url.includes('/api/v1/absences/abs-1')) return jsonResponse(sampleAbsence);
      return jsonResponse({});
    });

    const user = userEvent.setup();
    render(
      <MemoryRouter initialEntries={['/absences/abs-1/recovery']}>
        <Routes>
          <Route path="/absences/:id/recovery" element={<RecoveryPage />} />
        </Routes>
      </MemoryRouter>,
    );

    const runButtons = await screen.findAllByRole('button', { name: /run recovery analysis/i });
    await user.click(runButtons[0]);

    expect(await screen.findByText('Recommended Balance')).toBeInTheDocument();
    expect(screen.getByText('Fewest Changes')).toBeInTheDocument();
    expect(screen.getByText(/82\.0/)).toBeInTheDocument();
    expect(screen.getByText(/\+4h/)).toBeInTheDocument();

    // Expand score breakdown
    const breakdownBtn = screen.getAllByRole('button', { name: /score breakdown/i })[0];
    await user.click(breakdownBtn);
    expect(await screen.findByText(/S2 Perturbation/i)).toBeInTheDocument();

    // Request employee consent
    await user.click(screen.getAllByRole('button', { name: /request employee consent/i })[0]);
    expect(await screen.findByText(/created 1 atomic consent request/i)).toBeInTheDocument();
  });

  it('displays honest proven INFEASIBLE diagnostics and never claims success', async () => {
    const infRun: RecoveryRunResponse = {
      ...feasibleRun,
      runId: 'run-inf',
      status: 'INFEASIBLE',
      plans: [],
      diagnostics: {
        truncatedBySafetyGuard: false,
        provenInfeasible: true,
        gaps: [
          {
            shiftId: 's3',
            candidatesEvaluated: 12,
            rejectionCounts: {
              EMPLOYEE_ABSENT: 1,
              CERT_EXPIRED: 1,
              EMPLOYEE_UNAVAILABLE: 1,
              SKILL_MISSING: 9,
            },
            suggestedActions: ['1 candidate(s) lack a valid unexpired certification.'],
          },
        ],
      },
    };
    sessionStorage.setItem('crewsync.lastRunId.abs-1', 'run-inf');
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.includes('/api/v1/absences/abs-1')) {
        return jsonResponse({ ...sampleAbsence, status: 'UNRESOLVABLE' });
      }
      if (url.includes('/api/v1/recovery-runs/run-inf')) return jsonResponse(infRun);
      return jsonResponse({});
    });

    render(
      <MemoryRouter initialEntries={['/absences/abs-1/recovery']}>
        <Routes>
          <Route path="/absences/:id/recovery" element={<RecoveryPage />} />
        </Routes>
      </MemoryRouter>,
    );

    expect(
      await screen.findByText(/No Feasible Recovery Plan Exists \(Proven INFEASIBLE\)/i),
    ).toBeInTheDocument();
    expect(screen.getByText(/Cert Expired/i)).toBeInTheDocument();
    expect(screen.getByText('9')).toBeInTheDocument();
  });

  it('validates that OT threshold cannot exceed weekly hard cap in Settings', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      jsonResponse({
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
      }),
    );

    const user = userEvent.setup();
    render(
      <MemoryRouter>
        <SettingsPage />
      </MemoryRouter>,
    );

    const otInput = await screen.findByLabelText(/soft ot threshold/i);
    await user.clear(otInput);
    await user.type(otInput, '3000');
    await user.click(screen.getByRole('button', { name: /save rules/i }));

    expect(
      await screen.findByText(/overtime threshold cannot exceed the weekly hard cap/i),
    ).toBeInTheDocument();
  });

  it('loads precomputed recovery scenario via ?runId= query param using GET only', async () => {
    const absId = '1ed47ebb-2d5f-41d2-931a-90eb217fd706';
    const runId = '96bed449-13a1-40bb-83a9-7a2c527d5c1b';
    const postCalls: string[] = [];

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (init?.method === 'POST') postCalls.push(url);
      if (url.includes(`/api/v1/absences/${absId}`)) {
        return jsonResponse({ ...sampleAbsence, id: absId });
      }
      if (url.includes(`/api/v1/recovery-runs/${runId}`)) {
        return jsonResponse({ ...feasibleRun, runId, absenceId: absId });
      }
      return jsonResponse({});
    });

    render(
      <MemoryRouter initialEntries={[`/absences/${absId}/recovery?runId=${runId}`]}>
        <Routes>
          <Route path="/absences/:id/recovery" element={<RecoveryPage />} />
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByText('Recommended Balance')).toBeInTheDocument();
    expect(screen.getByText(/82\.0/)).toBeInTheDocument();
    expect(postCalls).toEqual([]);
  });
});
