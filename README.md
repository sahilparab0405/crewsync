# CrewSync — Intelligent Team Operations & Recovery Platform

CrewSync helps small teams handle unexpected pre-shift absences safely and fairly. Instead of scrambling through manual swaps that create hidden coverage gaps or accidental overtime, managers can evaluate compliant replacement options, compare trade-offs clearly, collect employee consent, and commit an audited recovery plan — or see honestly when no valid plan exists.

The included demonstration workplace is **Harbour Hearth Bistro**, a fictional 12-employee restaurant running configurable rules in `Asia/Kolkata`.

- **Live Application:** https://crewsync-7bqj.onrender.com
- **GitHub Repository:** https://github.com/sahilparab0405/crewsync

---

## The Problem

In small hospitality teams, last-minute pre-shift absences are usually handled over phone calls and chat threads. Those ad-hoc fixes often introduce secondary coverage gaps, unplanned overtime, repeated overload on dependable staff, and schedules that fall out of sync.

CrewSync addresses this by modelling the actual operational picture — shifts, attached responsibilities, required skills, certification expiries, opt-in availability, rest margins, and recent workload history — before proposing a change.

---

## How CrewSync Works

CrewSync follows a structured recovery workflow from disruption to committed schedule:

1. **Report the absence** — Mark an employee absent for a scheduled shift. The shift becomes `DISRUPTED` and its attached responsibilities become `UNCOVERED`.
2. **Evaluate feasible options** — A deterministic pure-Java recovery engine checks hard eligibility rules (`H1–H6`) and searches both direct replacements and two-step reassignment chains.
3. **Compare ranked plans** — Up to three diverse alternatives are ranked by overtime, disruption, and fairness (`S1–S3`), with plain-English rationales — or the engine returns `INFEASIBLE` with exact blocker counts.
4. **Collect employee consent** — Affected teammates receive in-app consent requests. Everyone involved must accept before approval; a single decline cancels sibling pending requests, rejects the plan, and returns the absence to `OPTIONS_READY`.
5. **Commit atomically** — When a manager approves a ready plan, CrewSync revalidates state and constraints inside one database transaction, updates shifts and duties, appends workload and audit records, and supersedes competing drafts.

---

## Try the Live Demo

Open https://crewsync-7bqj.onrender.com and select either one-click button under **Interactive Public Demo (Read-Only)** — no password is required:

- **Try Manager Demo** (`manager@harbourhearth.demo`) — Explore the operations overview, schedule, team fairness ledger, audit log, and direct shortcuts on the Manager Overview to all three precomputed recovery scenarios:
  1. **Direct Cover** (Tue 22 Dec, `FOH`) — Three eligible direct replacements ranked by workload fairness.
  2. **Two-Step Cascade** (Fri 25 Dec, Peak `GRILL_LEAD`) — A committed zero-overtime two-step chain outranking Maya's valid overtime direct cover.
  3. **Honest `INFEASIBLE`** (Sat 26 Dec, Overnight `BAR_LEAD`) — Proven infeasibility diagnostics showing expired certification and explicit unavailability blockers.
- **Try Employee Demo** (`rohan@harbourhearth.demo`) — Explore Rohan Kapoor's recovered Friday shift, strict opt-in availability rules, and consent request history (`Accepted` / `Declined`).

**Read-only demo & data scope:** The live site runs against a shared fictional **Harbour Hearth Bistro** dataset with `DEMO_READ_ONLY=true`. Authenticated operational write requests (`POST`, `PUT`, `PATCH`, and `DELETE` under `/api/v1/`, excluding `/api/v1/auth/*`) are rejected with HTTP `403 DEMO_READ_ONLY`. Unauthenticated requests are rejected with HTTP `401` before reaching the read-only filter, and authentication/session endpoints are excluded from the operational write guard. Lazy consent-expiry persistence is also skipped so every visitor sees consistent scenarios. *(Signing in still records session refresh tokens and `users.last_login_at`.)*

**Cold-start note:** Render Free sleeps after 15 minutes of inactivity, so the first request after sleep may take a few minutes to wake. The UI shows a waking-up banner while the service starts.

---

## Key Features

- **Pre-shift absence reporting:** Flags disrupted shifts and uncovered responsibilities immediately so managers see what needs coverage.
- **Deterministic recovery planning:** Produces repeatable results for identical schedule snapshots and policy settings using a standalone pure-Java engine.
- **Direct cover and two-step cascades:** Evaluates direct replacements, duty rebalancing, and two-step chains where a cross-trained teammate covers a critical role and another employee backfills the vacated shift.
- **Explainable plan comparison:** Shows action chains, signed minute deltas, added overtime, fairness impact, `S1–S3` score breakdowns, and plain-English ranking reasons.
- **Atomic employee consent:** Issues one in-app request per `(plan_id, employee_id)` with mobile-friendly accept/decline controls and automatic cleanup when anyone declines.
- **Transactional manager commit:** Revalidates optimistic versions, schedule snapshot hashes, and hard constraints before updating shifts, responsibilities, workload history, and audit logs together.
- **Fairness and audit tracking:** Maintains rolling 14-day extra minutes in an append-only `workload_ledger` and records state changes, rule edits, consent responses, and commits in `audit_logs`.
- **Honest infeasibility reporting:** Returns `INFEASIBLE` with per-constraint rejection counts when no valid full-coverage plan exists, distinguishing proven infeasibility from truncated searches.

---

## See It in Action

The demo data covers **December 21–27, 2026** (`@Profile("demo")`): 12 employees across `KITCHEN`, `FOH`, and `BAR`, with 7 skills and 8 responsibilities.

### 1. Clean Direct Cover — Tue Lunch (`2026-12-22`, FOH)
Priya is absent from `FLOOR_SECTION_A`. The engine returns three eligible `DIRECT_REPLACEMENT` options ranked by workload fairness. Imran ranks behind Dev and Sana because he already carries `+360m` of lookback extra work.

### 2. Two-Step Cascade — Fri Dinner (`2026-12-25`, Peak, Kitchen/Bar)
Vikram is absent from `GRILL_LEAD` (`CRITICAL`). Moving Rohan (`GRILL L2`) off `BAR_SUPPORT` and backfilling his bar shift avoids overtime (`0m OT`), outranking Maya's valid direct cover (`38h → 44h ≤ 48h`, `+240m OT`). In the full 12-employee dataset, Arjun's lower baseline load ranks him ahead of Neha as the top backfill (`80.768` vs `81.952`); both cascades beat Maya (`257.609`).

### 3. Honest `INFEASIBLE` — Sat Overnight (`2026-12-26 → 27`, Bar)
Arjun is absent from `BAR_LEAD`, which requires an unexpired `ALCOHOL_SERVICE_CERT`. Rohan's certification is expired and Neha is explicitly marked `DATE_UNAVAILABLE`. The engine reports `INFEASIBLE` with exact rejection counts (`CERT_EXPIRED=1`, `EMPLOYEE_ABSENT=1`, `EMPLOYEE_UNAVAILABLE=1`, `SKILL_MISSING=9`), confirming infeasibility was proven rather than truncated.

### Demo Accounts & Sign-In Methods

| Account | Role | Passwordless Public Demo | Traditional Email/Password Login |
| --- | --- | :---: | :---: |
| `manager@harbourhearth.demo` | `MANAGER` | **Try Manager Demo** | Supported (seeded password; configurable via `DEMO_SEED_PASSWORD`) |
| `rohan@harbourhearth.demo` | `EMPLOYEE` | **Try Employee Demo** | Supported (seeded password; configurable via `DEMO_SEED_PASSWORD`) |
| `neha@harbourhearth.demo` | `EMPLOYEE` | — | Supported (seeded password; configurable via `DEMO_SEED_PASSWORD`) |
| `maya@harbourhearth.demo` | `EMPLOYEE` | — | Supported (seeded password; configurable via `DEMO_SEED_PASSWORD`) |

The one-click demo buttons sign in through `POST /api/v1/auth/demo-login` without manual email or password entry. Traditional email/password login is supported for all four seeded accounts; their password is assigned during demo seeding and can be configured via `DEMO_SEED_PASSWORD`. Public passwords are not published in this repository.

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

*Note: The desktop and mobile login screenshots below were captured before the one-click **Interactive Public Demo (Read-Only)** buttons were added in commit `7eba1df`.*

#### Desktop Login (`1440×900`)
![Desktop login page with CrewSync branding, sign-in form, and seeded demo email identifiers](docs/screenshots/01-login-desktop.png)

#### Mobile Login (`390×844`)
![Mobile login page rendered at 390 by 844 with stacked form and seeded demo email details](docs/screenshots/02-login-mobile.png)

---

## Technology Stack & Architecture

CrewSync is structured as a single-service, same-origin modular monolith paired with a separate pure-Java engine module. During the Docker build, the compiled React/Vite bundle is copied into Spring Boot's static resources so one service serves both the SPA and REST API from the same origin.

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
| Frontend | React 19, TypeScript (strict), Vite 8, Tailwind CSS v4 (`@tailwindcss/vite`), React Router 7, Lucide Icons, Vitest 4 + React Testing Library |
| Backend | Java 21 bytecode (verified locally on JDK 26.0.2), Spring Boot `4.1.4`, Spring Security 7, OAuth2 Resource Server (Nimbus HS256 JWT), Spring Data JPA, Flyway, Springdoc OpenAPI `3.2.0`, Maven Wrapper (`3.9.12`) |
| Recovery Engine | `crewsync-engine` — pure Java module with zero Spring, JPA, or external solver dependencies |
| Database | PostgreSQL 17 on Neon Free Tier, 17-table schema (`V1__init_schema.sql`), `btree_gist` exclusion constraint (`excl_shift_no_overlap`) |
| Deployment & CI | Render Free Web Service (remote 3-stage `Dockerfile`, non-root JRE 21 Alpine runtime), GitHub Actions (`.github/workflows/ci.yml`) |

For deeper technical references, see [Architecture Overview](docs/ARCHITECTURE.md) and [Recovery Engine Design](docs/RECOVERY_ENGINE.md).

---

## Engineering Highlights

- **Pure-Java recovery engine:** `crewsync-engine` keeps constraint evaluation, scoring, and bounded direct/two-step cascade search isolated from Spring and JPA, making core scheduling logic fast to test and easy to reason about.
- **Hard constraints vs. soft ranking:** Hard constraints (`H1–H6`) filter out invalid assignments — active/non-absent & cycle guard (`H1`), strict opt-in full-shift availability with precedence `DATE_UNAVAILABLE > DATE_AVAILABLE > RECURRING_UNAVAILABLE > RECURRING_AVAILABLE > NOT eligible` (`H2`), no shift overlap (`H3`), required skill/proficiency/unexpired certification (`H4`), minimum rest (`H5`), and daily/weekly hard caps (`H6`). Soft scoring (`S1–S3`) ranks valid plans by overtime added above threshold (`S1`), schedule perturbation with deduplicated peak moves (`S2`), and a configurable two-factor fairness penalty (`S3`) combining current-week load (`0.60`) and 14-day lookback extra minutes (`0.40`).
- **Bounded search with honest truncation:** Enforces a `1,000 ms` search budget and `10,000`-node ceiling while tracking `truncatedBySafetyGuard`, so an incomplete search never falsely claims infeasibility is proven.
- **Fairness ledger isolation:** Historical extra minutes live in an append-only `workload_ledger` used only for fairness scoring and are never double-counted into scheduled weekly hours.
- **Role-based consent enforcement:** Backend RBAC supports two roles (`MANAGER`, `EMPLOYEE`). Only the assigned employee can accept or decline their own consent request; managers and unrelated employees receive `403`.
- **Transactional commit and two-phase shift updates:** Before committing, CrewSync rebuilds a canonical SHA-256 snapshot hash (including individual `workload_ledger` rows) and revalidates `H1–H6`. Reassigned shifts use a two-phase detach-and-flush sequence so PostgreSQL's immediate `excl_shift_no_overlap` exclusion constraint does not reject valid mid-transaction cascade swaps.
- **Deterministic concurrency locking:** All 11 snapshot-invalidating write paths acquire a `PESSIMISTIC_WRITE` lock on `restaurant_settings (id = 1)`. `commitPlan()` enforces a fixed lock order (`restaurant_settings (1) → recovery_plan → shifts ORDER BY id ASC`) to prevent race conditions and deadlocks.
- **Authentication, cookies, and error handling:** Uses 15-minute HS256 JWTs held strictly in memory, 7-day rotating SHA-256-hashed refresh tokens (`HttpOnly; SameSite=Lax; Path=/api/v1/auth`), exact `Origin` and `Sec-Fetch-Site` checks on cookie endpoints, BCrypt hashing, `10/min/IP` login rate limiting, and RFC 9457 `ProblemDetail` responses with `X-Correlation-Id` for mapped errors (including `400 INVALID_PARAMETER`, `400 MALFORMED_REQUEST`, and `404 NOT_FOUND`) without leaking stack traces or internal details.
- **Guarded public demo mode:** `POST /api/v1/auth/demo-login` (`DemoAuthController`) registers only when `@Profile("demo")` and `crewsync.demo.public-access-enabled=true` (defaults to `false`). It accepts only the `MANAGER` or `EMPLOYEE` enum — mapped exclusively to `manager@harbourhearth.demo` or `rohan@harbourhearth.demo` — and reuses origin checks, rate limiting, and refresh-cookie issuance. When `crewsync.demo.read-only=true` under the `demo` profile, `DemoReadOnlyFilter` runs inside `SecurityFilterChain` after `AuthorizationFilter` (preserving `401` before `403` and echoing `X-Correlation-Id`), blocking all 18 operational write routes with `403 DEMO_READ_ONLY`, while `RecoveryService.listMyConsents()` skips lazy expiry writes.
- **Explicit timezone handling:** The runtime JVM defaults to `UTC` to match PostgreSQL `TIMESTAMPTZ` storage, while business dates and availability windows convert explicitly using `ZoneId.of("Asia/Kolkata")`.

---

## Testing & Verification

### Automated Tests & CI

- **Backend (Maven Surefire):** **96 passed, 0 failed, 0 errors, 0 skipped**
  - `crewsync-engine` (`20` tests): constraints, fairness, deduplicated peak-move scoring, two-step cascade planner, truncation honesty, and randomized snapshot verification.
  - `crewsync-api` (`76` tests): auth, JWT issuer validation, refresh concurrency, demo-login allowlist and disabled-mode gating, `DemoReadOnlyFilter` across all 18 operational write routes and filter ordering, lazy consent-expiry read-only guard, RBAC, exception handling, availability precedence and end-of-day precision, snapshot hashing, two-phase commit, locking fence wiring, demo seeder, and Flyway schema contract.
- **Frontend (Vitest + React Testing Library):** **13 passed** across `3` mocked unit/component test files covering auth/route guards, silent refresh, one-click Manager and Employee demo login, the read-only banner, three scenario shortcuts, `?runId=` `GET`-only recovery loading, plan comparison, `INFEASIBLE` diagnostics, and employee consent states.
- **Typecheck & build:** `npm run typecheck` (`0` errors) and `npm run build` (Vite production bundle) passed.
- **GitHub Actions CI:** `.github/workflows/ci.yml` runs backend `./mvnw -B test` (Temurin JDK 21) and frontend `npm ci`, `npm run typecheck`, `npm test`, and `npm run build` (Node 22). Latest `main` workflow run `51319925650` (commit `7eba1df`) completed successfully.

### Live Integration & Production Checks

These checks were run separately from the automated unit suites:

- **Neon PostgreSQL 17 integration:** Verified Flyway `V1__init_schema.sql` (`17` application tables, `btree_gist`), Hibernate `ddl-auto: validate`, idempotent Harbour Hearth Bistro seeding, all three live recovery scenarios, the employee consent flow, and two-phase transactional commit (`APPROVED_COMMITTED`, sibling superseding, `workload_ledger`, and `audit_logs`).
- **Live PostgreSQL concurrency:** Verified across independent direct database connections (`pg_backend_pid()` blocking, `pg_stat_activity`/`pg_locks`, deterministic shift lock order, lock release on commit/rollback, and rollback atomicity).
- **Local packaging & memory smoke test:** Packaged fat JAR (`64.45 MB`) run locally in read-only `default` profile with Render JVM heap/GC flags (Windows JDK `26.0.2`, excluding Linux-only `-XX:+UseContainerSupport`), peaking at `345.41 MB` working set (`359.07 MB` private memory).
- **Live Render checks (`https://crewsync-7bqj.onrender.com`):** Verified `/actuator/health` (`200 UP`), `/login` (`200` SPA HTML), unknown route (`404 NOT_FOUND`), unauthenticated malformed UUID (`401`), authenticated malformed UUID (`400 INVALID_PARAMETER`), and authenticated malformed JSON commit (`400 MALFORMED_REQUEST`), confirming no unintended business-table mutations on Neon.

---

## Run Locally

### Prerequisites

- **Java 21+** (compiles to Java 21 bytecode via Maven Wrapper; no global Maven install required)
- **Node.js 22+** and **npm**
- A **PostgreSQL 16/17 database** (a free **Neon** project is recommended; neither local PostgreSQL nor Docker is required)

### 1. Configure Environment Variables

Copy `.env.example` to `.env` (`.env` is gitignored — never commit real credentials):

```powershell
Copy-Item .env.example .env
```

| Variable | Purpose |
| --- | --- |
| `DB_URL` | Pooled PostgreSQL JDBC URL (`-pooler` on Neon) with `?sslmode=require` for runtime HikariCP |
| `FLYWAY_DB_URL` | Direct (non-pooled) PostgreSQL JDBC URL with `?sslmode=require` for Flyway advisory locks |
| `DB_USER` / `DB_PASSWORD` | Database credentials |
| `JWT_SECRET` | Random HS256 secret (at least 32 bytes / 256 bits) |
| `COOKIE_SECURE` | `false` for local HTTP development, `true` for HTTPS production |
| `ALLOWED_ORIGINS` | Comma-separated origins allowed for `/auth/refresh` and `/auth/logout` |
| `SWAGGER_ENABLED` | `true` to expose `/swagger-ui/index.html` and `/v3/api-docs` (`false` in public live deployment) |
| `SPRING_PROFILES_ACTIVE` | Set to `demo` to enable Harbour Hearth Bistro seeding and demo-gated features |
| `DEMO_SEED_PASSWORD` | Password assigned to seeded demo accounts under the `demo` profile |
| `DEMO_PUBLIC_ACCESS_ENABLED` | `true` to register `POST /api/v1/auth/demo-login` (defaults to `false`; requires `SPRING_PROFILES_ACTIVE=demo`) |
| `DEMO_READ_ONLY` | `true` to enable `DemoReadOnlyFilter` and skip lazy consent-expiry writes (defaults to `false`; requires `SPRING_PROFILES_ACTIVE=demo`) |

Spring Boot does not load `.env` automatically — export the variables into your shell or IDE run configuration before starting the backend. All three demo variables (`SPRING_PROFILES_ACTIVE=demo`, `DEMO_PUBLIC_ACCESS_ENABLED=true`, and `DEMO_READ_ONLY=true`) must be enabled together to run the read-only public demo.

### 2. Run Automated Tests & Frontend Build

```powershell
# Backend
cd backend
.\mvnw.cmd -B test   # macOS/Linux: ./mvnw -B test

# Frontend
cd ..\frontend
npm ci
npm run typecheck
npm test
npm run build
```

### 3. Start the Development Servers

Start the backend with your environment variables loaded and the `demo` profile active:

```powershell
cd backend
.\mvnw.cmd -B install -DskipTests
.\mvnw.cmd -pl crewsync-api spring-boot:run -Dspring-boot.run.profiles=demo
```

In a second terminal, start Vite (proxies `/api` and `/actuator` to `http://localhost:8080` per `frontend/vite.config.ts`):

```powershell
cd frontend
npm run dev
```

Open `http://localhost:5173`. Swagger UI is available at `http://localhost:8080/swagger-ui/index.html` when `SWAGGER_ENABLED=true`.

---

## Deployment

CrewSync runs on a **Render Free Web Service** backed by **Neon Free PostgreSQL**. Render builds the repository remotely using the root three-stage `Dockerfile`, serves both the React bundle and Spring Boot API on the same origin, and checks `/actuator/health`.

Production settings for the live demo:
- `COOKIE_SECURE=true`
- `ALLOWED_ORIGINS=https://<your-service>.onrender.com`
- `SWAGGER_ENABLED=false`
- `SPRING_PROFILES_ACTIVE=demo`
- `DEMO_PUBLIC_ACCESS_ENABLED=true`
- `DEMO_READ_ONLY=true`

All three must be active together for the passwordless read-only demo.

To stay within Render Free's 512 MB RAM ceiling, the `Dockerfile` configures `JAVA_TOOL_OPTIONS` with `-Duser.timezone=UTC`, `-XX:+UseContainerSupport`, `-XX:MaxRAMPercentage=65.0`, `-Xmx320m`, `-XX:+UseSerialGC`, `-Xss512k`, `-XX:ReservedCodeCacheSize=32m`, and `-XX:MaxMetaspaceSize=128m`.

---

## Scope, Limitations & Future Possibilities

### Current Scope & Boundaries
- **Demonstration application:** Built around one fictional workplace (`Harbour Hearth Bistro`, 12 seeded employees, 2 roles, and unexpected pre-shift absences).
- **Demo rules, not legal compliance:** Default constraints (`9h daily / 48h weekly hard cap / 10h minimum rest / 40h soft overtime threshold` in `Asia/Kolkata`) are fictional demonstration rules rather than statutory labor guidance.
- **Deferred features (not implemented):** Multi-tenancy, `SUPERVISOR` roles, degraded-coverage fallback (`DEGRADED_COVERAGE`), mid-shift or simultaneous multi-disruptions, demand forecasting, SMS/WhatsApp notifications, verbal consent overrides, payroll/HR/POS integrations, and BI analytics.
- **Free-tier operational limits:** Render Free sleeps after 15 minutes of inactivity (taking a few minutes to wake, with a UI banner). Neon Free scales to zero after 5 minutes idle (~1–2s wake) and provides limited point-in-time recovery without scheduled backups; schema and demo data remain reproducible from Git. Free-tier terms remain subject to vendor policies.

### Known Notes
- `GET /api/v1/absences/{id}` does not return historical `recoveryRuns[]`; the Recovery page accepts `?runId=` query parameters (used by the three Manager Overview shortcuts), falls back to the latest run ID in `sessionStorage`, and includes a manual Load Run ID field.
- No manager read endpoint lists per-employee `consent_requests` after a full page reload (the UI shows them immediately on plan selection and displays live aggregate `approvalStatus` from the run).
- Live consent timeout expiry (`120m`) is covered by static code inspection and unit tests rather than a live 2-hour production wait.
- `HttpRequestMethodNotSupportedException` (`405`) is not yet explicitly mapped in `GlobalExceptionHandler`.

### Future Possibilities
Natural extensions beyond the current scope include multi-location support, outbound notifications (email/SMS/WhatsApp), reloadable manager consent-history views, explicit `405` exception mapping, degraded-coverage fallback planning, and payroll or POS integrations.
