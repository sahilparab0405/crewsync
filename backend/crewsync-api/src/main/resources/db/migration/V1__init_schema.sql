-- CrewSync V3 — Single-Restaurant Lean Schema (17 Tables)
-- Engine: PostgreSQL 16/17 (Neon Free Tier)
-- Conventions:
--   - UUID PKs (except single-row restaurant_settings id = 1)
--   - TIMESTAMPTZ in UTC (overnight-safe)
--   - VARCHAR + CHECK constraints for enums
--   - Optimistic locking version INT on mutable aggregates
--   - JSONB strictly for immutable snapshots/traces

CREATE EXTENSION IF NOT EXISTS btree_gist;

-- 1. restaurant_settings (single-row demo rules; NOT legal compliance presets)
CREATE TABLE restaurant_settings (
    id                                SMALLINT     PRIMARY KEY CHECK (id = 1),
    restaurant_name                   VARCHAR(100) NOT NULL,
    timezone                          VARCHAR(64)  NOT NULL DEFAULT 'Asia/Kolkata',
    min_rest_minutes                  INT          NOT NULL DEFAULT 600 CHECK (min_rest_minutes BETWEEN 0 AND 1440),
    max_daily_minutes                 INT          NOT NULL DEFAULT 540 CHECK (max_daily_minutes BETWEEN 60 AND 960),
    max_weekly_minutes                INT          NOT NULL DEFAULT 2880 CHECK (max_weekly_minutes BETWEEN 60 AND 4320),
    overtime_threshold_weekly_minutes INT          NOT NULL DEFAULT 2400 CHECK (overtime_threshold_weekly_minutes > 0),
    fairness_lookback_days            INT          NOT NULL DEFAULT 14 CHECK (fairness_lookback_days BETWEEN 7 AND 90),
    max_chain_depth                   SMALLINT     NOT NULL DEFAULT 2 CHECK (max_chain_depth BETWEEN 1 AND 2),
    consent_timeout_minutes           INT          NOT NULL DEFAULT 120 CHECK (consent_timeout_minutes BETWEEN 15 AND 1440),
    updated_at                        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT chk_ot_le_max_weekly CHECK (overtime_threshold_weekly_minutes <= max_weekly_minutes)
);

-- 2. skills
CREATE TABLE skills (
    id               UUID        PRIMARY KEY,
    code             VARCHAR(40) NOT NULL UNIQUE,
    name             VARCHAR(80) NOT NULL,
    is_certification BOOLEAN     NOT NULL DEFAULT false
);

-- 3. employees
CREATE TABLE employees (
    id                          UUID         PRIMARY KEY,
    employee_code               VARCHAR(24)  NOT NULL UNIQUE,
    full_name                   VARCHAR(120) NOT NULL,
    department                  VARCHAR(16)  NOT NULL CHECK (department IN ('KITCHEN', 'FOH', 'BAR')),
    target_weekly_minutes       INT          NOT NULL CHECK (target_weekly_minutes > 0 AND target_weekly_minutes <= 3600),
    max_weekly_minutes_override INT          NULL CHECK (max_weekly_minutes_override IS NULL OR (max_weekly_minutes_override > 0 AND max_weekly_minutes_override <= 3600)),
    active                      BOOLEAN      NOT NULL DEFAULT true,
    version                     INT          NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_employees_dept_active ON employees (department, active);

-- 4. users
CREATE TABLE users (
    id            UUID         PRIMARY KEY,
    employee_id   UUID         NULL UNIQUE REFERENCES employees (id),
    email         VARCHAR(160) NOT NULL,
    password_hash VARCHAR(120) NOT NULL,
    full_name     VARCHAR(120) NOT NULL,
    role          VARCHAR(16)  NOT NULL CHECK (role IN ('MANAGER', 'EMPLOYEE')),
    active        BOOLEAN      NOT NULL DEFAULT true,
    last_login_at TIMESTAMPTZ  NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_users_email_lower ON users (LOWER(email));

-- 5. refresh_tokens (rotating opaque SHA-256-hashed refresh tokens)
CREATE TABLE refresh_tokens (
    id             UUID        PRIMARY KEY,
    user_id        UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash     CHAR(64)    NOT NULL UNIQUE,
    expires_at     TIMESTAMPTZ NOT NULL,
    revoked_at     TIMESTAMPTZ NULL,
    replaced_by_id UUID        NULL REFERENCES refresh_tokens (id),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_refresh_tokens_user_active ON refresh_tokens (user_id, revoked_at, expires_at);

-- 6. employee_skills
CREATE TABLE employee_skills (
    employee_id       UUID     NOT NULL REFERENCES employees (id) ON DELETE CASCADE,
    skill_id          UUID     NOT NULL REFERENCES skills (id),
    proficiency_level SMALLINT NOT NULL CHECK (proficiency_level BETWEEN 1 AND 3),
    certified         BOOLEAN  NOT NULL DEFAULT false,
    expires_at        DATE     NULL,
    PRIMARY KEY (employee_id, skill_id)
);

CREATE INDEX idx_employee_skills_skill ON employee_skills (skill_id, employee_id);

-- 7. employee_availability (strict opt-in availability — D-01)
-- Precedence: DATE_UNAVAILABLE > DATE_AVAILABLE > RECURRING_UNAVAILABLE > RECURRING_AVAILABLE > NOT eligible
CREATE TABLE employee_availability (
    id            UUID         PRIMARY KEY,
    employee_id   UUID         NOT NULL REFERENCES employees (id) ON DELETE CASCADE,
    window_type   VARCHAR(24)  NOT NULL CHECK (window_type IN ('RECURRING_AVAILABLE', 'RECURRING_UNAVAILABLE', 'DATE_AVAILABLE', 'DATE_UNAVAILABLE')),
    day_of_week   SMALLINT     NULL CHECK (day_of_week IS NULL OR (day_of_week BETWEEN 1 AND 7)),
    specific_date DATE         NULL,
    start_time    TIME         NOT NULL,
    end_time      TIME         NOT NULL,
    notes         VARCHAR(200) NULL,
    CONSTRAINT chk_availability_time_order CHECK (end_time > start_time),
    CONSTRAINT chk_availability_window_target CHECK (
        (window_type LIKE 'RECURRING%' AND day_of_week IS NOT NULL AND specific_date IS NULL) OR
        (window_type LIKE 'DATE%' AND specific_date IS NOT NULL AND day_of_week IS NULL)
    )
);

CREATE INDEX idx_availability_emp_date ON employee_availability (employee_id, specific_date);
CREATE INDEX idx_availability_emp_dow  ON employee_availability (employee_id, day_of_week);

-- 8. responsibilities
CREATE TABLE responsibilities (
    id                     UUID         PRIMARY KEY,
    code                   VARCHAR(40)  NOT NULL UNIQUE,
    name                   VARCHAR(100) NOT NULL,
    department             VARCHAR(16)  NOT NULL CHECK (department IN ('KITCHEN', 'FOH', 'BAR')),
    criticality            VARCHAR(16)  NOT NULL CHECK (criticality IN ('CRITICAL', 'HIGH', 'STANDARD', 'LOW')),
    required_skill_id      UUID         NULL REFERENCES skills (id),
    min_proficiency        SMALLINT     NOT NULL DEFAULT 1 CHECK (min_proficiency BETWEEN 1 AND 3),
    requires_certification BOOLEAN      NOT NULL DEFAULT false,
    can_share_on_duty      BOOLEAN      NOT NULL DEFAULT true
);

-- 9. shifts (overnight-safe TIMESTAMPTZ UTC)
CREATE TABLE shifts (
    id                   UUID        PRIMARY KEY,
    department           VARCHAR(16) NOT NULL CHECK (department IN ('KITCHEN', 'FOH', 'BAR')),
    shift_date           DATE        NOT NULL,
    start_at             TIMESTAMPTZ NOT NULL,
    end_at               TIMESTAMPTZ NOT NULL,
    assigned_employee_id UUID        NULL REFERENCES employees (id),
    status               VARCHAR(16) NOT NULL CHECK (status IN ('SCHEDULED', 'DISRUPTED', 'RECOVERED', 'CANCELLED')),
    is_peak_shift        BOOLEAN     NOT NULL DEFAULT false,
    version              INT         NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_shift_duration CHECK (end_at > start_at AND (end_at - start_at) <= INTERVAL '16 hours'),
    CONSTRAINT excl_shift_no_overlap EXCLUDE USING gist (
        assigned_employee_id WITH =,
        tstzrange(start_at, end_at, '[)') WITH &&
    ) WHERE (assigned_employee_id IS NOT NULL AND status <> 'CANCELLED')
);

CREATE INDEX idx_shifts_window   ON shifts (start_at, end_at);
CREATE INDEX idx_shifts_emp_time ON shifts (assigned_employee_id, start_at);

-- 10. shift_responsibilities
CREATE TABLE shift_responsibilities (
    id                   UUID        PRIMARY KEY,
    shift_id             UUID        NOT NULL REFERENCES shifts (id) ON DELETE CASCADE,
    responsibility_id    UUID        NOT NULL REFERENCES responsibilities (id),
    assigned_employee_id UUID        NULL REFERENCES employees (id),
    coverage_status      VARCHAR(16) NOT NULL CHECK (coverage_status IN ('COVERED', 'UNCOVERED', 'REASSIGNED')),
    CONSTRAINT uq_shift_responsibility UNIQUE (shift_id, responsibility_id)
);

-- 11. absences (single disruption type: pre-shift unexpected absence)
CREATE TABLE absences (
    id                  UUID         PRIMARY KEY,
    shift_id            UUID         NOT NULL REFERENCES shifts (id),
    employee_id         UUID         NOT NULL REFERENCES employees (id),
    reason_notes        VARCHAR(400) NULL,
    status              VARCHAR(24)  NOT NULL CHECK (status IN ('OPEN', 'OPTIONS_READY', 'AWAITING_CONSENT', 'READY_FOR_APPROVAL', 'RESOLVED', 'UNRESOLVABLE', 'CANCELLED')),
    reported_by_user_id UUID         NOT NULL REFERENCES users (id),
    resolved_plan_id    UUID         NULL,
    outcome_status      VARCHAR(24)  NULL CHECK (outcome_status IS NULL OR outcome_status IN ('WORKED', 'PARTIAL_ISSUE', 'REQUIRED_RE_RECOVERY')),
    outcome_notes       VARCHAR(400) NULL,
    version             INT          NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_absences_active_shift
    ON absences (shift_id)
    WHERE status NOT IN ('RESOLVED', 'CANCELLED');

-- 12. recovery_runs (append-only; retains INFEASIBLE diagnostics when 0 plans exist)
CREATE TABLE recovery_runs (
    id                          UUID        PRIMARY KEY,
    absence_id                  UUID        NOT NULL REFERENCES absences (id),
    triggered_by_user_id        UUID        NOT NULL REFERENCES users (id),
    status                      VARCHAR(24) NOT NULL CHECK (status IN ('FEASIBLE_PLANS_FOUND', 'INFEASIBLE')),
    engine_version              VARCHAR(24) NOT NULL,
    max_chain_depth             SMALLINT    NOT NULL CHECK (max_chain_depth BETWEEN 1 AND 2),
    evaluated_nodes             INT         NOT NULL CHECK (evaluated_nodes >= 0),
    duration_ms                 INT         NOT NULL CHECK (duration_ms >= 0),
    base_schedule_snapshot_hash CHAR(64)    NOT NULL,
    diagnostics_json            JSONB       NOT NULL,
    created_at                  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_recovery_runs_absence ON recovery_runs (absence_id, created_at DESC);

-- 13. recovery_plans (also stores terminal approval — no separate approvals table)
CREATE TABLE recovery_plans (
    id                          UUID           PRIMARY KEY,
    recovery_run_id             UUID           NOT NULL REFERENCES recovery_runs (id),
    rank_order                  SMALLINT       NOT NULL CHECK (rank_order BETWEEN 1 AND 3),
    plan_type                   VARCHAR(24)    NOT NULL CHECK (plan_type IN ('DIRECT_REPLACEMENT', 'TWO_STEP_CASCADE', 'DUTY_REBALANCE')),
    total_penalty               NUMERIC(10, 3) NOT NULL,
    overtime_minutes_added      INT            NOT NULL DEFAULT 0 CHECK (overtime_minutes_added >= 0),
    employees_affected_count    SMALLINT       NOT NULL CHECK (employees_affected_count >= 0),
    changes_count               SMALLINT       NOT NULL CHECK (changes_count > 0),
    uncovered_duties_count      SMALLINT       NOT NULL DEFAULT 0 CHECK (uncovered_duties_count = 0),
    approval_status             VARCHAR(24)    NOT NULL CHECK (approval_status IN ('DRAFT', 'SELECTED_FOR_CONSENT', 'READY_FOR_APPROVAL', 'APPROVED_COMMITTED', 'REJECTED', 'SUPERSEDED', 'EXPIRED')),
    badge_label                 VARCHAR(40)    NOT NULL,
    explanation_summary         TEXT           NOT NULL,
    score_breakdown_json        JSONB          NOT NULL,
    base_schedule_snapshot_hash CHAR(64)       NOT NULL,
    approved_by_user_id         UUID           NULL REFERENCES users (id),
    approved_at                 TIMESTAMPTZ    NULL,
    version                     INT            NOT NULL DEFAULT 0,
    created_at                  TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT uq_recovery_plan_rank UNIQUE (recovery_run_id, rank_order)
);

-- Link absences.resolved_plan_id once recovery_plans exists
ALTER TABLE absences
    ADD CONSTRAINT fk_absences_resolved_plan
    FOREIGN KEY (resolved_plan_id) REFERENCES recovery_plans (id);

-- 14. recovery_plan_changes
CREATE TABLE recovery_plan_changes (
    id                      UUID         PRIMARY KEY,
    plan_id                 UUID         NOT NULL REFERENCES recovery_plans (id) ON DELETE CASCADE,
    step_order              SMALLINT     NOT NULL CHECK (step_order > 0),
    change_type             VARCHAR(28)  NOT NULL CHECK (change_type IN ('ASSIGN_SHIFT', 'REASSIGN_SHIFT', 'REASSIGN_RESPONSIBILITY')),
    shift_id                UUID         NOT NULL REFERENCES shifts (id),
    shift_responsibility_id UUID         NULL REFERENCES shift_responsibilities (id),
    from_employee_id        UUID         NULL REFERENCES employees (id),
    to_employee_id          UUID         NULL REFERENCES employees (id),
    delta_minutes           INT          NOT NULL DEFAULT 0,
    impact_reason           VARCHAR(300) NOT NULL,
    CONSTRAINT uq_plan_step_order UNIQUE (plan_id, step_order)
);

-- 15. consent_requests (atomic per-plan, per-employee)
CREATE TABLE consent_requests (
    id             UUID         PRIMARY KEY,
    plan_id        UUID         NOT NULL REFERENCES recovery_plans (id) ON DELETE CASCADE,
    employee_id    UUID         NOT NULL REFERENCES employees (id),
    status         VARCHAR(16)  NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED', 'CANCELLED')),
    prompt_summary VARCHAR(500) NOT NULL,
    employee_note  VARCHAR(400) NULL,
    requested_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at     TIMESTAMPTZ  NOT NULL,
    responded_at   TIMESTAMPTZ  NULL,
    version        INT          NOT NULL DEFAULT 0,
    CONSTRAINT uq_consent_plan_employee UNIQUE (plan_id, employee_id)
);

CREATE INDEX idx_consent_employee_status ON consent_requests (employee_id, status, expires_at);

-- 16. workload_ledger (append-only rolling fairness history)
CREATE TABLE workload_ledger (
    id            UUID        PRIMARY KEY,
    employee_id   UUID        NOT NULL REFERENCES employees (id),
    event_date    DATE        NOT NULL,
    shift_id      UUID        NULL REFERENCES shifts (id),
    source_type   VARCHAR(24) NOT NULL CHECK (source_type IN ('COMMITTED_RECOVERY', 'EXTRA_SHIFT', 'MANUAL_ADJUSTMENT')),
    minutes_delta INT         NOT NULL,
    plan_id       UUID        NULL REFERENCES recovery_plans (id),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_workload_ledger_emp_date ON workload_ledger (employee_id, event_date DESC);

-- 17. audit_logs (append-only decision & security history)
CREATE TABLE audit_logs (
    id             UUID        PRIMARY KEY,
    actor_user_id  UUID        NULL REFERENCES users (id),
    action         VARCHAR(64) NOT NULL,
    entity_type    VARCHAR(32) NOT NULL,
    entity_id      UUID        NOT NULL,
    before_json    JSONB       NULL,
    after_json     JSONB       NULL,
    correlation_id VARCHAR(64) NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_audit_logs_created ON audit_logs (created_at DESC);
CREATE INDEX idx_audit_logs_entity  ON audit_logs (entity_type, entity_id);
