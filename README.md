# CrewSync — Intelligent Team Operations & Recovery Platform

> **V3 Lean Portfolio Edition** — Helps a small restaurant manager recover unexpected **pre-shift employee absences** using a pure-Java deterministic optimisation engine, explainable Top-3 comparisons, atomic employee consent, and concurrency-safe transactional commits.

> **Status:** Backend (Phases 1–4), pure-Java recovery engine, React 19 frontend (Phase 5), Dockerfile, CI workflow, and local production packaging complete. **Live Neon/Render deployment, fat-JAR memory smoke test, and live screenshots are pending** external Neon/Render/GitHub account configuration.

---

## Architecture

Single-service **same-origin modular monolith** embedding a **pure-Java recovery engine** (`crewsync-engine` has zero Spring/JPA imports). In production, a remote multi-stage Docker build bundles the built React/Vite SPA inside Spring Boot's static resources.

```mermaid
flowchart LR
    UI["React 19 + TS + Vite 8 + Tailwind v4"] -->|"Same-Origin HTTPS"| API["crewsync-api (Spring Boot 4.1.4)"]
    API --> AUTH["auth & settings"]
    API --> WF["workforce & scheduling"]
    API --> REC["recovery (absence, consent, commit)"]
    REC -->|"Immutable PlanningSnapshot"| ENG["crewsync-engine (Pure Java)"]
    ENG -->|"Top 3 Plans or INFEASIBLE"| REC
    API -->|"JPA / Hikari (max 4) + Flyway"| DB[("Neon Free PostgreSQL")]
```

---

## Key Capabilities (Harbour Hearth Bistro Demo)

- **12 seeded employees** across **3 departments** (`KITCHEN`, `FOH`, `BAR`), **7 skills**, **8 responsibilities**, **2 roles** (`MANAGER`, `EMPLOYEE`).
- **Pure-Java deterministic recovery engine (`H1–H6`):** strict opt-in availability (`DATE_UNAVAILABLE > DATE_AVAILABLE > RECURRING_UNAVAILABLE > RECURRING_AVAILABLE > NOT eligible`), no overlap, skill/proficiency/unexpired certification checks, minimum rest (`10h`), daily cap (`9h`), weekly hard cap (`48h`), soft OT threshold (`40h`). *Configurable fictional demo constraints in `Asia/Kolkata`, not legal compliance presets.*
- **2-step cascade repair:** Reassigns an already-scheduled cross-trained employee to cover a critical shift and backfills their vacated slot to avoid overtime and unfair workload.
- **Honest `INFEASIBLE` reporting:** Never fabricates feasible plans or overrides hard rules; distinguishes *proven infeasible* from *safety-guard truncated* searches (`1,000 ms` / `10,000` nodes).
- **Atomic consent & concurrency-safe commit:** 1 consent request per `(plan_id, employee_id)`, strict target-employee ownership (`403` for other employees and managers), canonical SHA-256 snapshot hash (including individual `workload_ledger` rows), and singleton `restaurant_settings (id = 1)` `PESSIMISTIC_WRITE` serialization fence (`settings → plan → shifts ORDER BY id`).
- **Security:** 15-min HS256 JWT (in-memory only in React) + 7-day rotating SHA-256-hashed refresh token (`HttpOnly; SameSite=Lax` cookie), Origin check, BCrypt 12, login rate limiter (10/min/IP), RFC 9457 `ProblemDetail`.

### Three Seeded Demo Scenarios (Week of `2026-12-21` to `2026-12-27`)
1. **Clean Direct Cover (Tue Lunch, FOH):** Priya absent → eligible replacements ranked by fairness (`Imran` carries `+6h` lookback extra).
2. **Two-Step Cascade (Fri Dinner, Kitchen/Bar):** Vikram absent from `GRILL_LEAD [CRITICAL]` → Rohan (`GRILL L2`) moves from `BAR_SUPPORT`, backfilled by Arjun/Neha (`0 OT`), beating Maya's direct cover (`38h → 44h ≤ 48h`, `+240m OT`).
3. **Honest `INFEASIBLE` (Sat Overnight, Bar):** Arjun absent from `BAR_LEAD` (`ALCOHOL_SERVICE_CERT` required); Rohan's cert is expired and Neha is explicitly `DATE_UNAVAILABLE`. Zero feasible alternatives returned.

---

## Tech Stack

| Layer | Technologies |
| --- | --- |
| **Backend** | Java 21 bytecode (JDK 26.0.2 verified), Spring Boot `4.1.4`, Spring Security 7, OAuth2 Resource Server (Nimbus HS256), Spring Data JPA, Flyway, Springdoc OpenAPI `3.2.0`, Maven Wrapper `3.9.12` |
| **Engine** | Pure Java (`crewsync-engine`) — zero Spring/JPA dependencies |
| **Database** | PostgreSQL 16/17 (Neon Free Tier), 17-table `V1__init_schema.sql` (`btree_gist` exclusion constraint) |
| **Frontend** | React 19, TypeScript (strict), Vite 8, Tailwind CSS v4, React Router 7, Lucide Icons, Vitest 4 + React Testing Library |
| **CI / Deploy** | GitHub Actions (`.github/workflows/ci.yml`), Render Free Web Service (remote multi-stage `Dockerfile`), Neon Free PostgreSQL |

---

## Local Development & Tests

### Backend (`78` tests: `19` engine + `59` API)
```powershell
cd backend
.\mvnw.cmd -B test
```

### Frontend (`10` tests + typecheck + production build)
```powershell
cd frontend
npm ci
npm run typecheck
npm test
npm run build
```

### Running Full Stack Locally (requires Neon Free PostgreSQL)
1. Copy `.env.example` to `.env` (never commit `.env`).
2. Supply Neon pooled URL (`DB_URL`, `-pooler`), direct URL (`FLYWAY_DB_URL`), `DB_USER`, `DB_PASSWORD`, a ≥32-byte `JWT_SECRET`, and `DEMO_SEED_PASSWORD`.
3. Run backend with `--spring.profiles.active=demo`, and frontend with `npm run dev` (proxies `/api` to `http://localhost:8080`).

### Demo Account Emails (`@Profile("demo")`)
Passwords come from `DEMO_SEED_PASSWORD` (no secrets hardcoded here):
- `manager@harbourhearth.demo` (`MANAGER`)
- `rohan@harbourhearth.demo` (`EMPLOYEE`)
- `neha@harbourhearth.demo` (`EMPLOYEE`)
- `maya@harbourhearth.demo` (`EMPLOYEE`)

---

## Free-Tier Deployment Guide (Render + Neon)

1. Push this repository to a **public GitHub repository** (confirm `.env` is ignored).
2. Create a **Neon Free PostgreSQL** project (`main` branch) and copy the pooled and direct JDBC URLs (`?sslmode=require`).
3. Create a **Render Free Web Service** connected to the repo (Runtime: **Docker**, root `Dockerfile`, Health Check Path: `/actuator/health`).
4. Set environment variables in Render (`DB_URL`, `FLYWAY_DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `COOKIE_SECURE=true`, `ALLOWED_ORIGINS=https://<your-service>.onrender.com`, `SPRING_PROFILES_ACTIVE=demo`, `DEMO_SEED_PASSWORD`).
5. **Memory tuning:** `Dockerfile` sets `SerialGC`, `-Xmx320m`, `-XX:MaxRAMPercentage=65.0`, `-XX:MaxMetaspaceSize=128m`, `-Xss512k`, `-XX:ReservedCodeCacheSize=32m`.

### Free-Tier & Backup Limitations (Honest Notes)
- **Zero-cost, not guaranteed permanently free:** Render Free and Neon Free limits are subject to vendor terms.
- **Cold starts:** Render Free sleeps after **15 min idle** (~60s wake on first request; UI displays a friendly waking-up banner). Neon Free scales to zero after **5 min idle** (~1–2s wake).
- **Backup limits:** Neon Free provides **6h PITR** (1 GB WAL history) and **1 manual snapshot**, with **no scheduled backups**. Schema and demo data are fully reproducible from Git (`V1__init_schema.sql` + `HarbourHearthDemoSeeder`).
- **Live URL & Screenshots:** *Pending initial Render + Neon deployment.*
