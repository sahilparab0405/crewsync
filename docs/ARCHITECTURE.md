# CrewSync V3 — System Architecture

CrewSync is a single-service, same-origin **modular monolith** paired with a **pure-Java deterministic recovery engine** (`crewsync-engine`). It targets a single restaurant (`Harbour Hearth Bistro`, 12 seeded staff) and focuses on recovering unexpected pre-shift employee absences.

---

## 1. High-Level Topology & Module Boundaries

During the multi-stage Docker build (`Dockerfile`), the compiled React/Vite bundle (`frontend/dist/`) is copied into Spring Boot static resources (`backend/crewsync-api/src/main/resources/static/`). One runtime container serves both the SPA and `/api/v1/*` over the same HTTPS origin.

```mermaid
flowchart LR
    Browser["React 19 + TS + Vite 8 + Tailwind v4"] -->|"Same-Origin HTTPS"| API["crewsync-api (Spring Boot 4.1.4)"]
    subgraph Monolith ["crewsync-api Modules"]
        Auth["auth & settings"]
        WF["workforce & scheduling"]
        Abs["absence"]
        Rec["recovery"]
        Seed["seed (@Profile demo)"]
        Shared["shared (ProblemDetail, Audit, CorrelationId)"]
    end
    API --- Monolith
    Rec -->|"Immutable PlanningSnapshot"| Engine["crewsync-engine (Pure Java)"]
    Engine -->|"RecoveryResult (Top 3 or INFEASIBLE)"| Rec
    API -->|"Spring Data JPA / HikariCP (max 4)"| PG[("Neon PostgreSQL 17 (pooled)")]
    API -->|"Flyway V1 (direct endpoint)"| PG
```

- **`backend/crewsync-engine` (pure Java):** Zero Spring, JPA, or external solver imports (`RecoveryEngineConfig` wires engine beans into Spring from `crewsync-api`). Test-only dependencies are JUnit Jupiter and AssertJ. Compiles to Java 21 bytecode (`<maven.compiler.release>21</maven.compiler.release>`).
- **`backend/crewsync-api` (Spring Boot 4.1.4):** Packages REST controllers, domain services, JPA repositories, Flyway migrations, Nimbus HS256 JWT resource server security, OpenAPI (`springdoc 3.2.0`, controlled by `SWAGGER_ENABLED`), and `SpaForwardController` (forwards React Router deep links to `index.html`).
- **`frontend/` (React 19 SPA):** Lightweight client using `react-router-dom` v7, `lucide-react`, and Tailwind CSS v4 (`@tailwindcss/vite`). No external state-management or query framework is used.

---

## 2. Backend / Frontend Interaction

- **API Client (`frontend/src/api/client.ts`):** Centralizes `fetch` calls with `credentials: 'include'`, attaches the in-memory `Authorization: Bearer` token, parses RFC 9457 `ProblemDetail` responses (including `code` and `correlationId`), and triggers a UI cold-start notice when requests take longer than 3 seconds.
- **Silent Single-Flight Refresh:** On mount and on `401` responses (excluding `/api/v1/auth/login`), `attemptSilentRefresh()` calls `POST /api/v1/auth/refresh` once and retries the failed request using the refreshed in-memory token.
- **Error Contract (`GlobalExceptionHandler.java`, `SecurityConfig.java`):** Mapped API errors and Spring Security authentication/access-denied responses return RFC 9457 `application/problem+json` with `type`, `title`, `status`, `detail`, `code`, and `correlationId` (matching the `X-Correlation-Id` response header):
  - `MethodArgumentTypeMismatchException` → `400 INVALID_PARAMETER`
  - `HttpMessageNotReadableException` → `400 MALFORMED_REQUEST`
  - `MethodArgumentNotValidException` → `400 VALIDATION_FAILED` (with `fieldErrors`)
  - `NoResourceFoundException` → `404 NOT_FOUND`
  - `AuthenticationException` → `401 UNAUTHENTICATED`, `AccessDeniedException` → `403 FORBIDDEN`
  - Unhandled `Exception` → `500 INTERNAL_ERROR` (generic message only; details logged server-side with `correlationId`)
- **Timezone Contract:** `CrewSyncApplication.main()` and `Dockerfile` set the JVM default timezone to `UTC`. PostgreSQL stores shift timestamps as `TIMESTAMPTZ` (UTC). Business dates, ISO weeks, and availability windows convert explicitly using the configured `ZoneId` (`Asia/Kolkata` in the demo seed).

---

## 3. Database Architecture (`V1__init_schema.sql`)

Single-restaurant PostgreSQL 17 schema (**17 application tables** + `flyway_schema_history`) with `btree_gist` enabled:

| Domain | Tables |
| --- | --- |
| **Config & Auth** | `restaurant_settings` (singleton `id = 1`), `users`, `refresh_tokens` (`CHAR(64)` SHA-256 hash) |
| **Workforce** | `skills`, `employees`, `employee_skills`, `employee_availability`, `responsibilities` |
| **Scheduling & Disruption** | `shifts`, `shift_responsibilities`, `absences` |
| **Recovery & Consent** | `recovery_runs` (append-only, `CHAR(64)` snapshot hash), `recovery_plans` (includes terminal approval state, `CHAR(64)` hash), `recovery_plan_changes`, `consent_requests` |
| **History & Audit** | `workload_ledger` (append-only), `audit_logs` (append-only) |

Key schema integrity features:
- **`excl_shift_no_overlap` (GiST exclusion constraint):** Prevents overlapping non-cancelled shifts assigned to the same employee (`assigned_employee_id IS NOT NULL AND status <> 'CANCELLED'`).
- **Partial unique & uniqueness guards:** `uq_absences_active_shift` (one active absence per shift), `uq_consent_plan_employee` (one consent per `(plan_id, employee_id)`), `uq_recovery_plan_rank`, `uq_plan_step_order`, `uq_users_email_lower`.
- **Hibernate validation:** Runs with `spring.jpa.hibernate.ddl-auto: validate` and `spring.jpa.open-in-view: false`. The three `CHAR(64)` hash columns (`RefreshToken.tokenHash`, `RecoveryRun.baseScheduleSnapshotHash`, `RecoveryPlan.baseScheduleSnapshotHash`) explicitly use `@JdbcTypeCode(SqlTypes.CHAR)` and `columnDefinition = "char(64)"`.
- **Dual Neon connection URLs:** `DB_URL` targets Neon's pooled (`-pooler`) endpoint for HikariCP (`maximum-pool-size: 4`), while `FLYWAY_DB_URL` targets the direct non-pooled endpoint for Flyway advisory locks (`?sslmode=require`).

---

## 4. Authentication & Authorization

- **Stateless Bearer JWT (`SecurityConfig.java`):** 15-minute `HS256` JWTs signed and verified via Spring Security OAuth2 Resource Server (`NimbusJwtEncoder` / `NimbusJwtDecoder`). `JwtValidators.createDefaultWithIssuer(issuer)` enforces signature, `exp`/`nbf`, and exact issuer (`crewsync`). Minimum 32-byte `JWT_SECRET` enforced at startup.
- **Rotating Refresh Cookie (`AuthController.java`, `RefreshTokenService.java`):** 7-day opaque token hashed with SHA-256 in `refresh_tokens`, delivered as `HttpOnly; SameSite=Lax; Path=/api/v1/auth` (`Secure` configurable via `COOKIE_SECURE`). Rotation uses pessimistic write locking and revokes active tokens on reuse or deactivated-user refresh (`noRollbackFor = ApiException.class` preserves revocations).
- **Origin & Rate-Limit Controls:** `/api/v1/auth/refresh` and `/api/v1/auth/logout` reject `Sec-Fetch-Site: cross-site`, missing `Origin`, and non-allowlisted `Origin` headers. `/api/v1/auth/login` applies a per-IP limiter (`10/min`). Passwords use `BCryptPasswordEncoder(12)`.
- **Security Headers & RBAC:** Stateless sessions, `X-Content-Type-Options`, `X-Frame-Options: DENY`, `Referrer-Policy: strict-origin-when-cross-origin`, and HSTS. Method-level `@PreAuthorize` enforces two roles (`ROLE_MANAGER`, `ROLE_EMPLOYEE`). Only the assigned target employee can respond to a consent request; managers and unrelated employees receive `403`.
- **Frontend Storage:** The access token lives strictly in JS module memory (never `localStorage` or `sessionStorage`).

---

## 5. Transactional Recovery Commit & Concurrency Protection

All **11** snapshot-invalidating write paths acquire a `PESSIMISTIC_WRITE` lock on the singleton row `restaurant_settings (id = 1)` before reading or mutating snapshot data:
- `SettingsService.update`
- `EmployeeService.{create, update, upsertSkills, addAvailability, deleteAvailability}`
- `SchedulingService.{create, update, cancel}`
- `AbsenceService.reportPreShiftAbsence`
- `RecoveryService.commitPlan`

`RecoveryService.commitPlan()` uses `@Transactional(noRollbackFor = ApiException.class)` and enforces a strict total lock order (`restaurant_settings (1) → recovery_plan → shifts ORDER BY id ASC`) to prevent race conditions and deadlocks.

```mermaid
sequenceDiagram
    participant M as Manager
    participant S as RecoveryService
    participant DB as PostgreSQL 17
    participant E as HardConstraintChecker

    M->>S: POST /recovery-plans/{planId}/commit (expectedVersion)
    S->>DB: Lock restaurant_settings (id = 1) FOR UPDATE
    S->>DB: Lock recovery_plan (planId) FOR UPDATE
    S->>S: Verify READY_FOR_APPROVAL, expectedVersion, all consents ACCEPTED
    S->>DB: Lock affected shifts ORDER BY id ASC FOR UPDATE
    S->>DB: Rebuild PlanningSnapshot & canonical SHA-256 hash
    alt Hash mismatch
        S-->>M: 409 STALE_SCHEDULE
    else Hash matches
        S->>E: validatePlan(freshSnapshot, actions) (H1-H6)
        S->>DB: Phase 1: detach reassigned shifts (assigned_employee_id = NULL) & flush
        S->>DB: Phase 2: apply final assignees/statuses & flush
        S->>DB: Update shift_responsibilities, append workload_ledger
        S->>DB: Mark plan APPROVED_COMMITTED, supersede sibling DRAFT plans
        S->>DB: Mark absence RESOLVED & append audit_logs
        S-->>M: 200 CommitPlanResponse
    end
```

The **two-phase detach-and-flush** step is required because PostgreSQL evaluates `excl_shift_no_overlap` immediately on each row update. Setting `assigned_employee_id = NULL` (which the partial exclusion predicate ignores) and flushing before applying final assignments allows 2-step cascade swaps to commit atomically inside one transaction.

---

## 6. Runtime & Deployment Characteristics

- **Container (`Dockerfile`):** 3-stage remote build (`node:22-alpine` → `eclipse-temurin:21-jdk-alpine` → `eclipse-temurin:21-jre-alpine`), running as non-root user `crewsync`.
- **JVM Options (`JAVA_TOOL_OPTIONS`):** `-Duser.timezone=UTC -XX:+UseContainerSupport -XX:MaxRAMPercentage=65.0 -Xmx320m -XX:+UseSerialGC -Xss512k -XX:ReservedCodeCacheSize=32m -XX:MaxMetaspaceSize=128m` (tuned for Render Free's 512 MB RAM ceiling; Tomcat max threads `20`, JMX disabled).
- **CI (`.github/workflows/ci.yml`):** Runs backend `./mvnw -B test` (Temurin JDK 21) and frontend `npm ci`, `npm run typecheck`, `npm test`, and `npm run build` (Node 22) on pushes and pull requests to `main`.
