// Strict TypeScript contracts mirroring implemented Spring Boot DTOs verbatim.

export type Role = 'MANAGER' | 'EMPLOYEE';
export type Department = 'KITCHEN' | 'FOH' | 'BAR';
export type Criticality = 'CRITICAL' | 'HIGH' | 'STANDARD' | 'LOW';
export type AvailabilityType =
  | 'RECURRING_AVAILABLE'
  | 'RECURRING_UNAVAILABLE'
  | 'DATE_AVAILABLE'
  | 'DATE_UNAVAILABLE';

export type ShiftStatus = 'SCHEDULED' | 'DISRUPTED' | 'RECOVERED' | 'CANCELLED';
export type CoverageStatus = 'COVERED' | 'UNCOVERED' | 'REASSIGNED';
export type AbsenceStatus =
  | 'OPEN'
  | 'OPTIONS_READY'
  | 'AWAITING_CONSENT'
  | 'READY_FOR_APPROVAL'
  | 'RESOLVED'
  | 'UNRESOLVABLE'
  | 'CANCELLED';
export type OutcomeStatus = 'WORKED' | 'PARTIAL_ISSUE' | 'REQUIRED_RE_RECOVERY';

export type RunStatus = 'FEASIBLE_PLANS_FOUND' | 'INFEASIBLE';
export type PlanType = 'DIRECT_REPLACEMENT' | 'TWO_STEP_CASCADE' | 'DUTY_REBALANCE';
export type ChangeType = 'ASSIGN_SHIFT' | 'REASSIGN_SHIFT' | 'REASSIGN_RESPONSIBILITY';
export type PlanApprovalStatus =
  | 'DRAFT'
  | 'SELECTED_FOR_CONSENT'
  | 'READY_FOR_APPROVAL'
  | 'APPROVED_COMMITTED'
  | 'REJECTED'
  | 'SUPERSEDED'
  | 'EXPIRED';
export type ConsentStatus = 'PENDING' | 'ACCEPTED' | 'DECLINED' | 'EXPIRED' | 'CANCELLED';

// --- RFC 9457 ProblemDetail ---
export interface FieldError {
  field: string;
  message: string;
}

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  code?: string;
  correlationId?: string;
  fieldErrors?: FieldError[];
}

// --- Auth ---
export interface UserSummary {
  id: string;
  email: string;
  fullName: string;
  role: Role;
  employeeId: string | null;
}

export interface AuthResponse {
  accessToken: string;
  user: UserSummary;
  demoReadOnly?: boolean;
}

export interface DemoLoginRequest {
  role: Role;
}

export interface LoginRequest {
  email: string;
  password: string;
}

// --- Settings ---
export interface SettingsResponse {
  restaurantName: string;
  timezone: string;
  minRestMinutes: number;
  maxDailyMinutes: number;
  maxWeeklyMinutes: number;
  overtimeThresholdWeeklyMinutes: number;
  fairnessLookbackDays: number;
  maxChainDepth: number;
  consentTimeoutMinutes: number;
  updatedAt: string;
}

export interface UpdateSettingsRequest {
  restaurantName: string;
  timezone: string;
  minRestMinutes: number;
  maxDailyMinutes: number;
  maxWeeklyMinutes: number;
  overtimeThresholdWeeklyMinutes: number;
  fairnessLookbackDays: number;
  maxChainDepth: number;
  consentTimeoutMinutes: number;
}

// --- Workforce ---
export interface SkillResponse {
  id: string;
  code: string;
  name: string;
  isCertification: boolean;
}

export interface ResponsibilityResponse {
  id: string;
  code: string;
  name: string;
  department: Department;
  criticality: Criticality;
  requiredSkillId: string | null;
  requiredSkillCode: string | null;
  minProficiency: number;
  requiresCertification: boolean;
  canShareOnDuty: boolean;
}

export interface EmployeeSkillResponse {
  skillId: string;
  skillCode: string;
  skillName: string;
  isCertification: boolean;
  proficiencyLevel: number;
  certified: boolean;
  expiresAt: string | null;
}

export interface EmployeeSkillGrantRequest {
  skillId: string;
  proficiencyLevel: number;
  certified: boolean;
  expiresAt: string | null;
}

export interface EmployeeResponse {
  id: string;
  employeeCode: string;
  fullName: string;
  department: Department;
  targetWeeklyMinutes: number;
  maxWeeklyMinutesOverride: number | null;
  active: boolean;
  version: number;
  createdAt: string;
  updatedAt: string;
  skills: EmployeeSkillResponse[];
}

export interface CreateEmployeeRequest {
  employeeCode: string;
  fullName: string;
  department: Department;
  targetWeeklyMinutes: number;
  maxWeeklyMinutesOverride: number | null;
  active: boolean;
}

export interface UpdateEmployeeRequest {
  fullName: string;
  department: Department;
  targetWeeklyMinutes: number;
  maxWeeklyMinutesOverride: number | null;
  active: boolean;
  expectedVersion: number;
}

export interface AvailabilityWindowResponse {
  id: string;
  employeeId: string;
  windowType: AvailabilityType;
  dayOfWeek: number | null;
  specificDate: string | null;
  startTime: string;
  endTime: string;
  notes: string | null;
}

export interface CreateAvailabilityRequest {
  windowType: AvailabilityType;
  dayOfWeek: number | null;
  specificDate: string | null;
  startTime: string;
  endTime: string;
  notes: string | null;
}

// --- Scheduling ---
export interface ShiftResponsibilityResponse {
  id: string;
  responsibilityId: string;
  responsibilityCode: string;
  responsibilityName: string;
  criticality: Criticality;
  assignedEmployeeId: string | null;
  assignedEmployeeName: string | null;
  coverageStatus: CoverageStatus;
}

export interface ShiftResponse {
  id: string;
  department: Department;
  shiftDate: string;
  startAt: string;
  endAt: string;
  assignedEmployeeId: string | null;
  assignedEmployeeName: string | null;
  status: ShiftStatus;
  isPeakShift: boolean;
  version: number;
  createdAt: string;
  updatedAt: string;
  responsibilities: ShiftResponsibilityResponse[];
}

export interface CreateShiftRequest {
  department: Department;
  startAt: string;
  endAt: string;
  assignedEmployeeId: string | null;
  isPeakShift: boolean;
  responsibilityIds: string[];
}

export interface UpdateShiftRequest extends CreateShiftRequest {
  expectedVersion: number;
}

// --- Absences ---
export interface ReportAbsenceRequest {
  shiftId: string;
  employeeId: string;
  reasonNotes: string | null;
}

export interface AbsenceResponse {
  id: string;
  shiftId: string;
  shiftDepartment: Department | null;
  shiftDate: string | null;
  shiftStartAt: string | null;
  shiftEndAt: string | null;
  employeeId: string;
  employeeName: string | null;
  reasonNotes: string | null;
  status: AbsenceStatus;
  reportedByUserId: string;
  resolvedPlanId: string | null;
  outcomeStatus: OutcomeStatus | null;
  outcomeNotes: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
}

// --- Recovery ---
export interface ScoreBreakdown {
  overtimePenalty: number;
  perturbationPenalty: number;
  fairnessPenalty: number;
}

export interface PlanChangeResponse {
  id: string;
  stepOrder: number;
  changeType: ChangeType;
  shiftId: string;
  shiftResponsibilityId: string | null;
  fromEmployeeId: string | null;
  fromEmployeeName: string | null;
  toEmployeeId: string | null;
  toEmployeeName: string | null;
  deltaMinutes: number;
  impactReason: string;
}

export interface RecoveryPlanResponse {
  planId: string;
  rankOrder: number;
  planType: PlanType;
  totalPenalty: number;
  scoreBreakdown: ScoreBreakdown;
  overtimeMinutesAdded: number;
  employeesAffectedCount: number;
  changesCount: number;
  uncoveredDutiesCount: number;
  approvalStatus: PlanApprovalStatus;
  badgeLabel: string;
  explanationSummary: string;
  baseScheduleSnapshotHash: string;
  approvedByUserId: string | null;
  approvedAt: string | null;
  version: number;
  changes: PlanChangeResponse[];
}

export interface GapDiagnosticsDto {
  shiftId: string;
  candidatesEvaluated: number;
  rejectionCounts: Record<string, number>;
  suggestedActions: string[];
}

export interface DiagnosticsPayload {
  gaps: GapDiagnosticsDto[];
  truncatedBySafetyGuard: boolean;
  provenInfeasible: boolean;
}

export interface RecoveryRunResponse {
  runId: string;
  absenceId: string;
  status: RunStatus;
  engineVersion: string;
  maxChainDepth: number;
  evaluatedNodes: number;
  durationMs: number;
  baseScheduleSnapshotHash: string;
  createdAt: string;
  plans: RecoveryPlanResponse[];
  diagnostics: DiagnosticsPayload;
}

export interface ConsentRequestSummary {
  id: string;
  planId: string;
  employeeId: string;
  employeeName: string | null;
  status: ConsentStatus;
  promptSummary: string;
  employeeNote: string | null;
  requestedAt: string;
  expiresAt: string;
  respondedAt: string | null;
  version: number;
  affectedChanges: PlanChangeResponse[];
}

export interface SelectPlanResponse {
  planId: string;
  approvalStatus: PlanApprovalStatus;
  absenceStatus: AbsenceStatus;
  version: number;
  consentRequests: ConsentRequestSummary[];
}

export interface CommitPlanResponse {
  planId: string;
  absenceId: string;
  approvalStatus: PlanApprovalStatus;
  absenceStatus: AbsenceStatus;
  approvedByUserId: string;
  approvedAt: string;
  version: number;
  shiftsUpdated: number;
  ledgerEntriesCreated: number;
}

export interface RejectPlanResponse {
  planId: string;
  absenceId: string;
  approvalStatus: PlanApprovalStatus;
  absenceStatus: AbsenceStatus;
  cancelledConsentRequests: number;
}

export interface RespondConsentRequest {
  decision: 'ACCEPTED' | 'DECLINED';
  note: string | null;
}

export interface RecordOutcomeRequest {
  outcomeStatus: OutcomeStatus;
  outcomeNotes: string | null;
}

export interface OutcomeResponse {
  absenceId: string;
  status: AbsenceStatus;
  outcomeStatus: OutcomeStatus;
  outcomeNotes: string | null;
  updatedAt: string;
}

export interface EmployeeFairnessItem {
  employeeId: string;
  employeeCode: string;
  fullName: string;
  department: Department;
  targetWeeklyMinutes: number;
  scheduledWeekMinutes: number;
  recentExtraMinutes: number;
  burdenIndex: number;
}

export interface FairnessSummaryResponse {
  lookbackDays: number;
  weekStart: string;
  weekEnd: string;
  employees: EmployeeFairnessItem[];
}

export interface AuditLogResponse {
  id: string;
  actorUserId: string | null;
  action: string;
  entityType: string;
  entityId: string;
  beforeJson: string | null;
  afterJson: string | null;
  correlationId: string | null;
  createdAt: string;
}

export interface PagedAuditLogsResponse {
  content: AuditLogResponse[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}
