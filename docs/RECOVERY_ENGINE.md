# CrewSync V3 — Recovery Engine Design

The recovery engine lives in `backend/crewsync-engine` (`RecoveryResult.ENGINE_VERSION = "1.0.0"`) as a **pure-Java, deterministic module** with zero Spring, JPA, or external solver dependencies. Given an immutable `PlanningSnapshot`, it returns up to 3 diverse, hard-constraint-valid recovery plans — or `INFEASIBLE` with exact diagnostics.

---

## 1. Hard Constraints (`H1–H6`)

Every candidate action and every committed plan is validated by `HardConstraintChecker` (`ViolationCode` values in parentheses):

| Rule | Meaning | Failure Code(s) |
| --- | --- | --- |
| **H1 — Active / Non-Absent / Cycle Guard** | Candidate must be active, not the absent employee, and (for cascade backfills) must not repeat the mover | `EMPLOYEE_INACTIVE`, `EMPLOYEE_ABSENT` |
| **H2 — Strict Opt-In Availability** | Employee must have an explicit `AVAILABLE` window covering the full shift (`[start, end)`) with no overlapping `UNAVAILABLE` override | `EMPLOYEE_UNAVAILABLE` |
| **H3 — No Shift Overlap** | Employee cannot hold another overlapping active shift after applying the proposed move | `TIME_OVERLAP` |
| **H4 — Skill, Proficiency & Certification** | Employee must hold every required skill at `>= minProficiency`, and required certifications must be `certified = true` and unexpired | `SKILL_MISSING`, `PROFICIENCY_LOW`, `CERT_MISSING`, `CERT_EXPIRED` |
| **H5 — Minimum Rest** | Gap between adjacent shifts must be at least `policy.minRestMinutes` (`600 min` / `10h` demo default) | `INSUFFICIENT_REST` |
| **H6 — Daily & Weekly Hard Caps** | Post-plan daily minutes must be `<= maxDailyMinutes` (`540 min` / `9h`) and ISO-week scheduled minutes must be `<= maxWeeklyMinutes` (`2880 min` / `48h`, or employee override if set) | `MAX_DAILY_EXCEEDED`, `MAX_WEEKLY_EXCEEDED` |

> Default hour and rest rules are **configurable fictional demonstration constraints**, not statutory or legal compliance presets.

### Availability Precedence & End-of-Day Handling
`AvailabilityEvaluator` evaluates windows in the restaurant's configured timezone (`Asia/Kolkata`) using strict opt-in precedence:

`DATE_UNAVAILABLE > DATE_AVAILABLE > RECURRING_UNAVAILABLE > RECURRING_AVAILABLE > NOT eligible`

Missing availability is never treated as available. To prevent PostgreSQL `TIME` precision differences from breaking full-day windows, the seeder persists end-of-day as `23:59:59`, which `AvailabilityEvaluator`, `HardConstraintChecker`, and `NaiveConstraintVerifier` consistently interpret as minute `1440` (while `23:59:00` remains `1439`).

### Commit-Time Validation (`validatePlan`)
Before committing, `HardConstraintChecker.validatePlan()` checks `fromEmployeeId` against the pre-plan shift/duty assignee, rejects duplicate or conflicting shift-level and duty-level actions, validates `shiftResponsibilityId` presence, applies changes preserving attached duties, and re-runs `H1–H6` across the full resulting schedule.

---

## 2. Soft Ranking (`S1–S3`)

All feasible plans satisfy `H1–H6` and are ranked by **lowest total penalty** (`ScoreBreakdown = S1 + S2 + S3`, rounded to 3 decimal places). Default weights live in `SoftWeights` and `FairnessConfig` as initial configurable engineering parameters (not empirically proven universal optima).

### S1 — Added Overtime (`SoftWeights.overtimeMinuteWeight = 1.0`)
```text
beforeOt      = max(0, beforeWeekMinutes - overtimeThresholdWeeklyMinutes)
afterOt       = max(0, afterWeekMinutes  - overtimeThresholdWeeklyMinutes)
overtimeAdded = sum over employees gaining minutes of max(0, afterOt - beforeOt)
S1            = overtimeAdded * 1.0
```
*(Demo threshold: `2400 min` / `40h`; hard cap `2880 min` / `48h`.)*

### S2 — Schedule Perturbation (`SoftWeights`)
```text
S2 = extraSteps     * 30.0   // max(0, actions.size() - 1)
   + crossDeptMoves * 20.0   // shift/reassign to a different department
   + peakMoves      * 15.0   // deduplicated Set<UUID> of vacated overlapping peak shifts
```
Each vacated peak shift is tracked in a `Set<UUID>` so a 2-step cascade referencing the same peak shift counts it only once (`15.0`, not `30.0`).

### S3 — Two-Factor Fairness (`FairnessCalculator` & `FairnessConfig`)
Defaults: `weekLoadWeight = 0.60`, `lookbackExtraWeight = 0.40`, `maxRatioClamp = 2.5`, `overloadThreshold = 1.15`, `spreadScale = 80.0`, `overloadTaxScale = 60.0`.

For each active employee `e` with target weekly minutes `T`, scheduled post-plan ISO-week minutes `W'`, and strictly prior rolling-lookback extra minutes `E` (from `workload_ledger`):

```text
weekRatio     = clamp(W' / T, 0.0, 2.5)
lookbackScale = 0.25 * T * (lookbackDays / 7.0)
extraRatio    = (lookbackScale <= 0 || E <= 0) ? 0.0 : clamp(E / lookbackScale, 0.0, 2.5)
B'(e)         = clamp(0.60 * weekRatio + 0.40 * extraRatio, 0.0, 2.5)

overloadTax   = sum over active e where (added > 0 && B'(e) > 1.15) of (B'(e) - 1.15)^2 * 60.0
S3            = stddev(B') * 80.0 + overloadTax
```

- **No double-counting:** `workload_ledger` minutes (`E`) affect **only** `extraRatio` inside `S3`. They are never added to `W'`, `H6` hour caps, or `S1` overtime.
- **Zero-addition exemption:** An already-overloaded employee who gains `0` minutes in a plan incurs `0.0` overload tax.
- **Full post-plan excess:** When an employee gains minutes and ends above `1.15`, `overloadTax` penalizes `(B'(e) - 1.15)^2 * 60.0` directly as implemented in `FairnessCalculator`.

---

## 3. Bounded Search & Outcomes

`BoundedChainRepairPlanner` sorts employees deterministically by `UUID` and explores three stages in order:

1. **Direct 1-step replacement (`DIRECT_REPLACEMENT`):** Checks every employee against the absent shift (`H1–H6`).
2. **On-duty duty rebalance (`DUTY_REBALANCE`):** Runs only when the absent shift has attached duties and **all** duties allow `canShareOnDuty`.
3. **Cycle-safe 2-step cascade (`TWO_STEP_CASCADE`):** Moves a cross-trained employee currently holding an overlapping shift into the absent shift, then finds a qualified backfill for the vacated shift (excluding the absent employee and the mover).

### Safety Bounds (`PolicyConfig`)
- `searchBudgetMs = 1000` (1,000 ms maximum search budget)
- `maxNodes = 10_000` (maximum evaluated nodes)
- `beamWidth = 8`, `maxChainDepth = 2`, `maxPlansReturned = 3`

### Result Outcomes (`RecoveryResult` & `RunStatus`)
- **`FEASIBLE_PLANS_FOUND`:** Returns up to 3 deduplicated, diverse feasible plans ranked by total penalty (`S1 + S2 + S3`).
- **`INFEASIBLE` (Proven):** `status == INFEASIBLE && !truncatedBySafetyGuard` (`isProvenInfeasible() == true`). Zero valid full-coverage plans exist; exact per-`ViolationCode` rejection counts and suggestions are returned.
- **`INFEASIBLE` (Truncated by Safety Guard):** `status == INFEASIBLE && truncatedBySafetyGuard` (`isProvenInfeasible() == false`). Keeps V1's 2-value DB `CHECK` constraint (`FEASIBLE_PLANS_FOUND`, `INFEASIBLE`) while explicitly reporting that the search stopped early at `maxNodes`/`searchBudgetMs` and **infeasibility is NOT proven**.

---

## 4. Snapshot Hashing & Stale-Plan Protection

`SnapshotHasher.sha256(...)` builds a deterministic canonical UTF-8 payload (sorted by UUID/key) and hashes it with SHA-256 (`CHAR(64)`). It excludes volatile fields (`createdAt`, `updatedAt`, notes, wall-clock time) and includes:

- **`POLICY`:** timezone, `minRestMinutes`, `maxDailyMinutes`, `maxWeeklyMinutes`, `overtimeThresholdWeeklyMinutes`, `fairnessLookbackDays`, `maxChainDepth`
- **`GAP`:** `absentShiftId`, `absentEmployeeId`
- **`EMP` & `SKILL`:** employee version, active flag, department, target weekly minutes, override, lookback extra minutes, skill proficiency, certification flag, expiry date
- **`AVAIL`:** window ID, employee, type, day-of-week / specific date, start/end times
- **`SHIFT` & `DUTY`:** shift version, department, date, UTC epoch millis (`startAt`, `endAt`), assignee, status, `isPeak`, duty coverage status, criticality, skill requirement, `canShareOnDuty`
- **`LEDGER`:** every individual `workload_ledger` entry included in the lookback window (`id`, `employeeId`, `eventDate`, `shiftId`, `sourceType`, `minutesDelta`, `planId`)

Both `selectPlan()` and `commitPlan()` reject the action with `409 STALE_SCHEDULE` if the freshly rebuilt hash differs from `plan.base_schedule_snapshot_hash`.

---

## 5. Worked Example — Scenario 2 (Two-Step Cascade, Fri `2026-12-25`)

Verified against the seeded 12-employee **Harbour Hearth Bistro** dataset on live Neon PostgreSQL (`recovery_run` `96bed449-13a1-40bb-83a9-7a2c527d5c1b`, `22` nodes, `11 ms`):

- **Disruption:** **Vikram Sharma (`EMP-K01`)** is absent from `S2-GRILL-FRI` (`KITCHEN`, Fri `17:00–23:00 IST`, `360 min`, `isPeak = true`, duty `GRILL_LEAD [CRITICAL]`, requires `GRILL L2`).
- **Policy:** `Asia/Kolkata`, `minRest = 600m`, `maxDaily = 540m`, `maxWeekly = 2880m`, `overtimeThreshold = 2400m`.

| Rank | Plan Type | Assignment Chain | `S1` (OT) | `S2` (Perturb) | `S3` (Fairness) | Total |
| :---: | --- | --- | ---: | ---: | ---: | ---: |
| **1** | `TWO_STEP_CASCADE` | **Rohan Kapoor** (`BAR_SUPPORT` → `GRILL_LEAD`), **Arjun Verma** (backfills `BAR_SUPPORT`) | `0.0` | `65.0` | `15.768` | **`80.768`** |
| **2** | `TWO_STEP_CASCADE` | **Rohan Kapoor** (`BAR_SUPPORT` → `GRILL_LEAD`), **Neha Patel** (backfills `BAR_SUPPORT`) | `0.0` | `65.0` | `16.952` | **`81.952`** |
| **3** | `DIRECT_REPLACEMENT` | **Maya Rao** directly covers `GRILL_LEAD` (`2280m → 2640m ≤ 2880m`, `+240m OT`) | `240.0` | `0.0` | `17.609` | **`257.609`** |

Breakdown highlights:
- **Cascade `S2 = 65.0`:** `30.0` (1 extra step) + `20.0` (cross-department move `BAR → KITCHEN`) + `15.0` (single deduplicated peak shift `S2-BAR-FRI`).
- **Maya's direct cover:** Starts at `2280 min` (`38h`), adds `360 min` (`6h`) → `2640 min` (`44h ≤ 48h` hard cap), incurring `240 min` of soft overtime above `2400 min` (`40h`). Her `+480 min` historical `workload_ledger` entry (`2026-12-13`, `EXTRA_SHIFT`) affects only `S3` fairness (`extraRatio = 480 / (0.25 × 2400 × 14/7) = 0.40`).
- **Why Arjun ranks above Neha:** In the 12-employee seed, Arjun starts with `360 min` (`6h / 40h` target) versus Neha's `1200 min` (`20h / 30h` target), producing a slightly lower fairness spread (`15.768` vs `16.952`). Both cascades outrank Maya's overtime option by `>175` points.
