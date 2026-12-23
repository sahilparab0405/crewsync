# CrewSync — Intelligent Team Operations & Recovery Platform

CrewSync is a full-stack workforce disruption recovery application built as a focused **V3 Lean Portfolio Edition**. CrewSync is not a conventional employee scheduling system; it focuses on evaluating and safely coordinating recovery actions after unexpected pre-shift absences. When an employee unexpectedly becomes unavailable before a scheduled shift, CrewSync helps a manager evaluate feasible alternatives, compare trade-offs transparently, collect affected employees' consent, and commit an audited recovery plan — or report honestly when no valid plan exists.

The included demonstration workplace is **Harbour Hearth Bistro**, a fictional 12-employee restaurant running configurable demo rules in `Asia/Kolkata`.

- **Live Application:** https://crewsync-7bqj.onrender.com
- **GitHub Repository:** https://github.com/sahilparab0405/crewsync

---

## Problem & Solution

In small hospitality teams, last-minute pre-shift absences are often resolved through ad-hoc phone calls and chat messages. Those manual swaps frequently create hidden secondary coverage gaps, accidental overtime, repeated overload on reliable staff, and out-of-sync schedules.

CrewSync models the actual operational state — shifts, attached responsibilities, skills, certification expiries, strict opt-in availability, rest margins, and rolling workload history — and runs a deterministic recovery engine to produce up to **3 diverse, explainable recovery plans** (including **2-step reassignment chains**) while refusing to fabricate infeasible options.

---

## Key Capabilities

- **Pre-Shift Absence Reporting:** Marks the disrupted shift `DISRUPTED` and its attached responsibilities `UNCOVERED` so managers see exactly what needs coverage.
- **Deterministic Recovery Planning:** Pure-Java engine validates hard constraints (`H1–H6`) and ranks feasible alternatives consistently for identical snapshots and policy settings.
- **Direct Cover & Two-Step Cascade Recovery:** Evaluates direct replacements, duty rebalancing, and 2-step chains where a cross-trained employee moves into a critical slot and a qualified teammate backfills the vacated shift.
- **Explainable Plan Comparison:** Displays step-by-step action chains, signed minute deltas, overtime added, fairness impact, `S1–S3` score breakdowns, and plain-English ranking rationales.
- **Atomic Employee Consent:** Creates one in-app consent request per `(plan_id, employee_id)`. Affected employees accept or decline from a mobile-friendly view; a decline cancels sibling pending requests, rejects the plan, and returns the absence to `OPTIONS_READY`.
- **Manager Approval & Transactional Commit:** Revalidates optimistic `version`, schedule snapshot hash, and hard constraints inside a single database transaction before updating shifts, duties, absence status, workload history, and audit records.
- **Workload Fairness & Audit History:** Tracks rolling 14-day extra minutes in an append-only `workload_ledger` and records state changes, rule edits, consent responses, and commits in an append-only `audit_logs` table.
- **Honest Infeasibility Reporting:** Returns pure `INFEASIBLE` with per-constraint rejection counts when zero valid full-coverage plans exist, and distinguishes proven infeasibility from safety-guard-truncated searches.

---

## Seeded Demo Scenarios (Harbour Hearth Bistro)

Seeded for the demonstration week of **December 21–27, 2026** (`@Profile("demo")`, 12 employees across `KITCHEN`, `FOH`, and `BAR`, 7 skills, 8 responsibilities):

1. **Clean Direct Cover (Tue Lunch, `2026-12-22`, FOH):** Priya is absent from `FLOOR_SECTION_A`. The engine returns three valid `DIRECT_REPLACEMENT` options ranked by workload fairness (Imran ranks behind Dev and Sana because he carries `+360m` of lookback extra work).
2. **Two-Step Cascade (Fri Dinner, `2026-12-25`, Peak, Kitchen/Bar):** Vikram is absent from `GRILL_LEAD` (`CRITICAL`). Moving Rohan (`GRILL L2`) off `BAR_SUPPORT` and backfilling his bar shift avoids overtime (`0m OT`), outranking Maya's valid direct cover (`38h → 44h ≤ 48h`, `+240m OT`). In the full 12-employee seed, Arjun's lower baseline load ranks him ahead of Neha as the top cascade backfill (`80.768` vs `81.952`); both cascades beat Maya (`257.609`).
3. **Honest `INFEASIBLE` (Sat Overnight, `2026-12-26` → `27`, Bar):** Arjun is absent from `BAR_LEAD`, which requires an unexpired `ALCOHOL_SERVICE_CERT`. Rohan's certification is expired and Neha is explicitly marked `DATE_UNAVAILABLE`. The engine returns `INFEASIBLE` with exact diagnostics (`CERT_EXPIRED=1`, `EMPLOYEE_ABSENT=1`, `EMPLOYEE_UNAVAILABLE=1`, `SKILL_MISSING=9`), confirming infeasibility was proven rather than truncated.

### Demo Account Emails

These emails are seeded account identifiers only (`@Profile("demo")`). Passwords are set from the `DEMO_SEED_PASSWORD` environment variable; no credentials are committed to the repository, and public login passwords are not provided:

- `manager@harbourhearth.demo` (`MANAGER`)
- `rohan@harbourhearth.demo` (`EMPLOYEE`)
- `neha@harbourhearth.demo` (`EMPLOYEE`)
- `maya@harbourhearth.demo` (`EMPLOYEE`)

---

## Technical Architecture

CrewSync is deployed as a **single-service, same-origin modular monolith** with a separate pure-Java engine module. During the remote Docker build on Render, the compiled React/Vite bundle is copied into Spring Boot's static resources, allowing one service to serve both the SPA and REST API over the same origin.

```mermaid
flowchart LR
    UI["React 19 + TypeScript + Vite 8 + Tailwind CSS v4"] -->|"Same-Origin HTTPS"| API["crewsync-api (Spring Boot 4.1.4)"]
    API --> AUTH["auth & settings"]
    API --> WF["workforce & scheduling"]
    API --> REC["recovery (absence, consent, commit)"]
    REC -->|"Immutable PlanningSnapshot"| ENG["crewsync-engine (Pure Java)"]
    ENG -->|"Top 3 Plans or INFEASIBLE"| REC
    API -->|"JPA / HikariCP (max 4) + Flyway"| DB[("Neon PostgreSQL 17")]
```

| Layer | Stack |
| --- | --- |
| **Frontend** | React 19, TypeScript (strict), Vite 8, Tailwind CSS v4 (`@tailwindcss/vite`), React Router 7, Lucide Icons, Vitest 4 + React Testing Library |
| **Backend** | Java 21 bytecode (verified locally on JDK 26.0.2), Spring Boot `4.1.4`, Spring Security 7, OAuth2 Resource Server (Nimbus HS256 JWT), Spring Data JPA, Flyway, Springdoc OpenAPI `3.2.0`, Maven Wrapper (`3.9.12`) |
| **Recovery Engine** | `crewsync-engine` — pure Java module with zero Spring, JPA, or external solver dependencies |
| **Database** | PostgreSQL 17 hosted on Neon Free Tier, 17-table schema (`V1__init_schema.sql`), `btree_gist` exclusion constraint (`excl_shift_no_overlap`) |
| **Deployment & CI** | Render Free Web Service (remote 3-stage `Dockerfile`, non-root JRE 21 Alpine runtime), GitHub Actions (`.github/workflows/ci.yml`) |

---

## Engineering Highlights

- **Hard Constraints vs Soft Ranking:**
  - Hard constraints (`H1–H6`): active/non-absent & cycle guard (`H1`), strict opt-in full-shift availability with precedence `DATE_UNAVAILABLE > DATE_AVAILABLE > RECURRING_UNAVAILABLE > RECURRING_AVAILABLE > NOT eligible` (`H2`), no shift overlap (`H3`), required skill/proficiency/unexpired certification (`H4`), minimum rest (`H5`), and daily/weekly hard caps (`H6`).
  - Soft scoring (`S1–S3`): added overtime above threshold (`S1`), schedule perturbation with deduplicated peak moves (`S2`), and a configurable 2-factor fairness penalty (`S3`) combining current-week load (`0.60`) and 14-day lookback extra minutes (`0.40`).
- **Bounded Recovery Search:** Enforces mandatory safety guards (`1,000 ms` search budget and `10,000` evaluated nodes) while tracking `truncatedBySafetyGuard` so an incomplete search never falsely claims infeasibility is proven.
- **Employee Consent & Manager Authorization:** Strict 2-role RBAC (`MANAGER`, `EMPLOYEE`) enforced on the backend. Only the target employee can respond to their consent request; managers and unrelated employees receive `403`.
- **Transactional Commit & Stale-Plan Protection:** Rebuilds a canonical SHA-256 schedule snapshot hash (including individual historical `workload_ledger` rows) and revalidates `H1–H6` before committing. Uses a **two-phase detach-and-flush** step when reassigning shifts so PostgreSQL's immediate `excl_shift_no_overlap` exclusion constraint does not reject mid-transaction cascade swaps.
- **Concurrency Protection & Fairness Ledger:** All 11 snapshot-invalidating mutation paths acquire a `PESSIMISTIC_WRITE` lock on `restaurant_settings (id = 1)`. `commitPlan()` enforces a deterministic total lock order (`restaurant_settings (1) → recovery_plan → shifts ORDER BY id ASC`) to prevent race conditions and deadlocks. Historical extra minutes remain isolated to the fairness calculation and are never double-counted into scheduled weekly hours.
- **Authentication & Error Handling:** 15-minute HS256 JWT (held strictly in JS memory, never in `localStorage`/`sessionStorage`), 7-day rotating SHA-256-hashed refresh token (`HttpOnly; SameSite=Lax; Path=/api/v1/auth` cookie), exact `Origin` and `Sec-Fetch-Site` enforcement on cookie endpoints, BCrypt password hashing, login rate limiting (`10/min/IP`), and RFC 9457 `ProblemDetail` responses with `X-Correlation-Id` (including `400 INVALID_PARAMETER`, `400 MALFORMED_REQUEST`, and `404 NOT_FOUND` without leaking stack traces or internal details).
- **Timezone Consistency:** Runtime JVM defaults to `UTC` (matching `TIMESTAMPTZ` storage in PostgreSQL), while restaurant business dates and availability windows convert explicitly via `ZoneId.of("Asia/Kolkata")`.

---

## Testing & Verification

### Automated Tests & CI

- **Backend (Maven Surefire):** **86 passed, 0 failed, 0 errors, 0 skipped**
  - `crewsync-engine`: `20` tests (constraints, fairness, deduplicated peak-move scoring, 2-step cascade planner, truncation honesty, randomized snapshot verification)
  - `crewsync-api`: `66` tests (auth/JWT issuer/refresh concurrency, RBAC, exception handling, availability precedence & end-of-day precision, snapshot hashing, two-phase commit, locking fence wiring, demo seeder, Flyway schema contract)
- **Frontend (Vitest + React Testing Library):** **10 passed** across `3` mocked unit/component test files (auth/route guards & silent refresh, recovery comparison & `INFEASIBLE` diagnostics, employee consent states)
- **Typecheck & Production Build:** `npm run typecheck` (`0` errors) and `npm run build` (Vite production bundle) passed.
- **GitHub Actions CI:** `.github/workflows/ci.yml` runs backend `./mvnw -B test` (Temurin JDK 21) and frontend `npm ci`, `npm run typecheck`, `npm test`, and `npm run build` (Node 22). Latest `main` workflow run (`51276352524`, commit `0a40440`) completed successfully.

### Live Integration & Manual Production Verification (Separate from Automated Unit Suites)

- **Neon PostgreSQL 17 Integration:** Verified Flyway `V1__init_schema.sql` (`17` app tables, `btree_gist`), Hibernate `ddl-auto: validate`, idempotent `Harbour Hearth Bistro` seeding, all 3 live recovery scenarios, full employee consent workflow, and two-phase transactional commit (`APPROVED_COMMITTED` + sibling superseding + `workload_ledger` + `audit_logs`).
- **Live PostgreSQL Concurrency:** Verified across independent direct database connections (`pg_backend_pid()` blocking, `pg_stat_activity`/`pg_locks`, deterministic shift lock order, lock release on commit and rollback, rollback atomicity).
- **Local Packaging & Resource Smoke Test:** Packaged fat JAR (`64.45 MB`) run locally in read-only `default` profile with Render JVM heap/GC limits (Windows JDK `26.0.2`, excluding Linux-only `-XX:+UseContainerSupport`), peaking at `345.41 MB` working set (`359.07 MB` private memory).
- **Live Render Production Checks (`https://crewsync-7bqj.onrender.com`):** Verified `/actuator/health` (`200 UP`), `/login` (`200` SPA HTML), unknown route (`404 NOT_FOUND`), unauthenticated malformed UUID (`401`), authenticated malformed UUID (`400 INVALID_PARAMETER`), and authenticated malformed JSON commit (`400 MALFORMED_REQUEST`), confirming zero unintended business-table mutations on Neon.

---

## Local Setup

### Prerequisites

- **Java 21+** (project compiles to Java 21 bytecode via Maven Wrapper — no global Maven installation required)
- **Node.js 22+** and **npm** (for the frontend)
- A **PostgreSQL 16/17 database** (a free **Neon** cloud project is recommended; **neither local PostgreSQL nor local Docker is required**)

### 1. Configure Environment Variables

Copy `.env.example` to `.env` (`.env` is gitignored — never commit real credentials):

```powershell
Copy-Item .env.example .env
```

Populate `.env` with your values:

| Variable | Purpose |
| --- | --- |
| `DB_URL` | Pooled PostgreSQL JDBC URL (`-pooler` on Neon) with `?sslmode=require` for runtime HikariCP |
| `FLYWAY_DB_URL` | Direct (non-pooled) PostgreSQL JDBC URL with `?sslmode=require` for Flyway advisory locks |
| `DB_USER` / `DB_PASSWORD` | Database credentials |
| `JWT_SECRET` | Random HS256 secret (at least 32 bytes / 256 bits) |
| `COOKIE_SECURE` | `false` for local HTTP development, `true` for HTTPS production |
| `ALLOWED_ORIGINS` | Comma-separated origins allowed for `/auth/refresh` and `/auth/logout` |
| `SWAGGER_ENABLED` | `true` to expose `/swagger-ui/index.html` and `/v3/api-docs` |
| `DEMO_SEED_PASSWORD` | Password assigned to seeded demo accounts under the `demo` profile |

*(Spring Boot does not load `.env` automatically — load the variables into your shell or IDE run configuration before starting the backend.)*

### 2. Run Backend Tests

```powershell
cd backend
.\mvnw.cmd -B test
```

*(On macOS/Linux, use `./mvnw -B test`.)*

### 3. Run Frontend Checks & Build

```powershell
cd frontend
npm ci
npm run typecheck
npm test
npm run build
```

### 4. Run Locally (Development Mode)

Start the backend (with env vars loaded and the `demo` profile enabled to seed Harbour Hearth Bistro):

```powershell
cd backend
.\mvnw.cmd -B install -DskipTests
.\mvnw.cmd -pl crewsync-api spring-boot:run -Dspring-boot.run.profiles=demo
```

In a second terminal, start the Vite dev server (proxies `/api` and `/actuator` to `http://localhost:8080` per `frontend/vite.config.ts`):

```powershell
cd frontend
npm run dev
```

Open `http://localhost:5173`. API documentation is available at `http://localhost:8080/swagger-ui/index.html` when `SWAGGER_ENABLED=true`.

---

## Deployment Notes (Free Tier)

The repository deploys to a **Render Free Web Service** (remote multi-stage Docker build from the root `Dockerfile`, health check `/actuator/health`, `COOKIE_SECURE=true`, `ALLOWED_ORIGINS=https://<your-service>.onrender.com`, `SPRING_PROFILES_ACTIVE=demo`) backed by **Neon Free PostgreSQL**.

The `Dockerfile` configures `JAVA_TOOL_OPTIONS` with `-Duser.timezone=UTC`, `-XX:+UseContainerSupport`, `-XX:MaxRAMPercentage=65.0`, `-Xmx320m`, `-XX:+UseSerialGC`, `-Xss512k`, `-XX:ReservedCodeCacheSize=32m`, and `-XX:MaxMetaspaceSize=128m` to fit within Render Free's 512 MB RAM ceiling.

---

## Scope & Limitations

- **Demonstration product, not production software:** Built as a focused single-restaurant V3 portfolio project (`Harbour Hearth Bistro`, 12 seeded employees, 2 roles, pre-shift unexpected absence only).
- **Configurable demo rules, not legal compliance:** The default `9h daily / 48h weekly hard cap / 10h minimum rest / 40h soft overtime threshold` values in `Asia/Kolkata` are fictional demonstration constraints and do not represent statutory labor advice.
- **Explicitly deferred features:** Multi-tenancy, `SUPERVISOR` roles, degraded-coverage fallback (`DEGRADED_COVERAGE`), mid-shift or simultaneous multi-disruptions, demand forecasting, SMS/WhatsApp notifications, verbal consent overrides, payroll/HR/POS integrations, and BI analytics.
- **Free-tier operational limits:** Render Free sleeps after 15 minutes of inactivity (a few minutes cold start; the UI displays a waking-up banner). Neon Free scales to zero after 5 minutes idle (~1–2s wake) and provides limited point-in-time recovery without scheduled backups; schema and demo data remain reproducible from Git. Free-tier availability is subject to vendor terms.
- **Minor known notes:**
  - `GET /api/v1/absences/{id}` does not return historical `recoveryRuns[]` (the UI remembers the latest run ID in `sessionStorage` and provides a manual Load Run ID field).
  - No manager read endpoint lists per-employee `consent_requests` after a full page reload (the UI shows them immediately on plan selection and displays live aggregate `approvalStatus` from the run).
  - Live consent timeout expiry (`120m`) is covered by static code inspection and unit tests rather than a live 2-hour production wait.
  - `HttpRequestMethodNotSupportedException` (`405`) is not yet explicitly mapped in `GlobalExceptionHandler`.

---

## Application Screenshots

Screenshots were captured from the deployed application (`https://crewsync-7bqj.onrender.com`) using seeded fictional **Harbour Hearth Bistro** data. No business or operational records were modified during the visual verification.

### Manager Experience

#### Operations Overview
![Manager operations overview dashboard showing active absences, disrupted shifts, weekly cap, open recovery queue, and highest fairness burden](docs/screenshots/03-manager-dashboard.png)

*Live disruption summary, open recovery queue, and rolling fairness burden scores (`B(e)`).*

#### Two-Step Cascade Recovery
![Two-step cascade recovery plan comparison showing ranked plans, 22 evaluated nodes, 11 ms duration, and committed plan status](docs/screenshots/04-two-step-cascade.png)

*Ranked Top-3 alternatives for Scenario 2 (`22` nodes, `11 ms`): two zero-overtime cascades outranking Maya's direct overtime option, with Plan #2 committed (`APPROVED_COMMITTED`).*

#### Honest `INFEASIBLE` Diagnostics
![Proven INFEASIBLE recovery screen showing exact per-constraint rejection breakdown for the Bar Lead certification absence](docs/screenshots/05-infeasible-recovery.png)

*Scenario 3 proves no compliant full-coverage plan exists (`CERT_EXPIRED=1`, `SKILL_MISSING=9`, `EMPLOYEE_ABSENT=1`, `EMPLOYEE_UNAVAILABLE=1`) rather than fabricating an invalid option.*

### Employee Experience

#### My Schedule
![Employee schedule view showing assigned shifts in Asia/Kolkata, recovered Grill Station Lead shift, and personal fairness burden](docs/screenshots/07-employee-schedule.png)

*Rohan Kapoor's assigned week in `Asia/Kolkata`, reflecting the committed Friday `GRILL_LEAD` reassignment and personal burden score (`B(e) = 0.45`).*

#### My Requests
![Employee consent history showing accepted and declined recovery requests with notes](docs/screenshots/09-employee-requests.png)

*Personal consent request history recording explicit `Accepted` and `Declined` decisions with optional employee notes.*

#### My Availability
![Employee strict opt-in availability view showing precedence rules and recurring windows](docs/screenshots/08-employee-availability.png)

*Strict opt-in availability management displaying the exact evaluation precedence rule and recurring weekly windows.*

### Responsive Design

#### Desktop Login (`1440×900`)
![Desktop login page with CrewSync branding, sign-in form, and seeded demo email identifiers](docs/screenshots/01-login-desktop.png)

#### Mobile Login (`390×844`)
![Mobile login page rendered at 390 by 844 with stacked form and demo email buttons](docs/screenshots/02-login-mobile.png)
