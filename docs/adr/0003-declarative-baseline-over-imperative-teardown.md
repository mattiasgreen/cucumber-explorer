---
status: accepted
---

# Declarative Baseline Convergence Over Imperative On-Demand Teardown

On-demand and pre-**Run** state preparation is modeled as declarative, idempotent **Baseline** convergence (`BaselineCallback` / `POST /api/baseline` / optional `resetToBaselineBeforeRun`) rather than imperative rollback or on-demand teardown, while **Teardown** remains strictly scoped to post-**Run** `@After` hook disposal (`RunContext.isTeardownEnabled()`).

## Considered Options

- **Imperative on-demand teardown / rollback ledger:** Track every resource ID created by exploratory **Run**s and delete them in reverse order. Breaks as soon as a **Run** crashes mid-way, a previous `@After` hook fails, or a tester mutates state manually in the portal, and requires stateful server-side storage and TTL sweepers.
- **Unconditional pre-run reset:** Always reset state before every **Run**. Breaks exploratory chaining where a tester intentionally runs a second scenario or **Slice** on top of existing state created by an earlier **Run** or manual portal action.
- **Declarative, idempotent Baseline convergence (chosen):** Consumers register a single stateless `BaselineCallback` (`void resetToBaseline(RunContext context)`) that converges the selected identities to a known starting state (for example, zero open loans or claims) regardless of how prior drift occurred. Testers can trigger **Reset to Baseline** on demand via a confirmation `<dialog>` or opt into **"Reset to Baseline before Run"** (unchecked by default) when they want a fresh starting point instead of chaining onto existing state.

## Consequences

- **Teardown** and **Baseline** have distinct, unambiguous roles in the domain model and UI: **Teardown** disposes of what a **Run** just created via `@After` hooks, whereas **Baseline** converges selected identities to a declared starting state before or between **Run**s.
- `BaselineCallback` must be written idempotently so running it twice in a row (or against already-clean identities) succeeds cleanly.
- Server remains 100% stateless with zero database or resource-tracking ledger.
