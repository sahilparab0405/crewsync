import { apiRequest } from './client';
import type {
  AbsenceResponse,
  AbsenceStatus,
  AuthResponse,
  AvailabilityWindowResponse,
  CommitPlanResponse,
  ConsentRequestSummary,
  CreateAvailabilityRequest,
  CreateEmployeeRequest,
  CreateShiftRequest,
  Department,
  EmployeeResponse,
  EmployeeSkillGrantRequest,
  EmployeeSkillResponse,
  FairnessSummaryResponse,
  LoginRequest,
  OutcomeResponse,
  PagedAuditLogsResponse,
  RecordOutcomeRequest,
  RecoveryRunResponse,
  RejectPlanResponse,
  ReportAbsenceRequest,
  RespondConsentRequest,
  ResponsibilityResponse,
  Role,
  SelectPlanResponse,
  SettingsResponse,
  ShiftResponse,
  SkillResponse,
  UpdateEmployeeRequest,
  UpdateSettingsRequest,
  UpdateShiftRequest,
  UserSummary,
} from '../types/api';

export const authApi = {
  login: (body: LoginRequest) =>
    apiRequest<AuthResponse>('/api/v1/auth/login', {
      method: 'POST',
      body,
      skipAuthHeader: true,
      skipAuthRetry: true,
    }),
  demoLogin: (role: Role) =>
    apiRequest<AuthResponse>('/api/v1/auth/demo-login', {
      method: 'POST',
      body: { role },
      skipAuthHeader: true,
      skipAuthRetry: true,
    }),
  logout: () =>
    apiRequest<void>('/api/v1/auth/logout', {
      method: 'POST',
      skipAuthRetry: true,
    }),
  me: () => apiRequest<UserSummary>('/api/v1/auth/me'),
};

export const settingsApi = {
  get: () => apiRequest<SettingsResponse>('/api/v1/settings'),
  update: (body: UpdateSettingsRequest) =>
    apiRequest<SettingsResponse>('/api/v1/settings', { method: 'PUT', body }),
};

export const workforceApi = {
  listSkills: () => apiRequest<SkillResponse[]>('/api/v1/skills'),
  listResponsibilities: () => apiRequest<ResponsibilityResponse[]>('/api/v1/responsibilities'),
  listEmployees: (params?: { department?: Department; active?: boolean }) => {
    const qs = new URLSearchParams();
    if (params?.department) qs.set('department', params.department);
    if (params?.active !== undefined) qs.set('active', String(params.active));
    const query = qs.toString();
    return apiRequest<EmployeeResponse[]>(`/api/v1/employees${query ? `?${query}` : ''}`);
  },
  getEmployee: (id: string) => apiRequest<EmployeeResponse>(`/api/v1/employees/${id}`),
  createEmployee: (body: CreateEmployeeRequest) =>
    apiRequest<EmployeeResponse>('/api/v1/employees', { method: 'POST', body }),
  updateEmployee: (id: string, body: UpdateEmployeeRequest) =>
    apiRequest<EmployeeResponse>(`/api/v1/employees/${id}`, { method: 'PUT', body }),
  upsertSkills: (employeeId: string, skills: EmployeeSkillGrantRequest[]) =>
    apiRequest<EmployeeSkillResponse[]>(`/api/v1/employees/${employeeId}/skills`, {
      method: 'PUT',
      body: { skills },
    }),
  listAvailability: (employeeId: string) =>
    apiRequest<AvailabilityWindowResponse[]>(`/api/v1/employees/${employeeId}/availability`),
  addAvailability: (employeeId: string, body: CreateAvailabilityRequest) =>
    apiRequest<AvailabilityWindowResponse>(`/api/v1/employees/${employeeId}/availability`, {
      method: 'POST',
      body,
    }),
  deleteAvailability: (employeeId: string, windowId: string) =>
    apiRequest<void>(`/api/v1/employees/${employeeId}/availability/${windowId}`, {
      method: 'DELETE',
    }),
};

export const schedulingApi = {
  listShifts: (params?: { from?: string; to?: string; department?: Department; mine?: boolean }) => {
    const qs = new URLSearchParams();
    if (params?.from) qs.set('from', params.from);
    if (params?.to) qs.set('to', params.to);
    if (params?.department) qs.set('department', params.department);
    if (params?.mine !== undefined) qs.set('mine', String(params.mine));
    const query = qs.toString();
    return apiRequest<ShiftResponse[]>(`/api/v1/shifts${query ? `?${query}` : ''}`);
  },
  createShift: (body: CreateShiftRequest) =>
    apiRequest<ShiftResponse>('/api/v1/shifts', { method: 'POST', body }),
  updateShift: (id: string, body: UpdateShiftRequest) =>
    apiRequest<ShiftResponse>(`/api/v1/shifts/${id}`, { method: 'PUT', body }),
  cancelShift: (id: string) =>
    apiRequest<ShiftResponse>(`/api/v1/shifts/${id}/cancel`, { method: 'PATCH' }),
};

export const absenceApi = {
  list: (status?: AbsenceStatus) => {
    const query = status ? `?status=${status}` : '';
    return apiRequest<AbsenceResponse[]>(`/api/v1/absences${query}`);
  },
  get: (id: string) => apiRequest<AbsenceResponse>(`/api/v1/absences/${id}`),
  report: (body: ReportAbsenceRequest) =>
    apiRequest<AbsenceResponse>('/api/v1/absences', { method: 'POST', body }),
  recordOutcome: (id: string, body: RecordOutcomeRequest) =>
    apiRequest<OutcomeResponse>(`/api/v1/absences/${id}/outcome`, { method: 'POST', body }),
};

export const recoveryApi = {
  run: (absenceId: string) =>
    apiRequest<RecoveryRunResponse>(`/api/v1/absences/${absenceId}/recovery-runs`, {
      method: 'POST',
    }),
  getRun: (runId: string) => apiRequest<RecoveryRunResponse>(`/api/v1/recovery-runs/${runId}`),
  selectPlan: (planId: string) =>
    apiRequest<SelectPlanResponse>(`/api/v1/recovery-plans/${planId}/select`, {
      method: 'POST',
    }),
  rejectPlan: (planId: string) =>
    apiRequest<RejectPlanResponse>(`/api/v1/recovery-plans/${planId}/reject`, {
      method: 'POST',
    }),
  commitPlan: (planId: string, expectedVersion: number) =>
    apiRequest<CommitPlanResponse>(`/api/v1/recovery-plans/${planId}/commit`, {
      method: 'POST',
      body: { expectedVersion },
    }),
  listMyConsents: () => apiRequest<ConsentRequestSummary[]>('/api/v1/consent-requests/mine'),
  respondToConsent: (id: string, body: RespondConsentRequest) =>
    apiRequest<ConsentRequestSummary>(`/api/v1/consent-requests/${id}/respond`, {
      method: 'POST',
      body,
    }),
  fairnessSummary: (days?: number) =>
    apiRequest<FairnessSummaryResponse>(
      `/api/v1/fairness/summary${days ? `?days=${days}` : ''}`,
    ),
  auditLogs: (page = 0, size = 20) =>
    apiRequest<PagedAuditLogsResponse>(`/api/v1/audit-logs?page=${page}&size=${size}`),
};
