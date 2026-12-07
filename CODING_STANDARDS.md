# Coding Standards (`cucumber-explorer`)

Pinned to `mattiasgreen/base@9d60119`. Deterministic rules (types, nullability, formatting, layer imports, Glossary banned synonyms, Outward Humble Shell Guard) are enforced mechanically; this file records the judgement-call principles behind them.

## 1. Strict Inward Layering (FCIS + Hexagonal)

Dependencies flow strictly inward:

```text
Driving Adapters (web/, cli/, api/, test harnesses)
        │
        ▼
Imperative Shell (shell/ + shell/ports/)   ◄─── Driven Adapters (platform/)
        │                                               │
        ▼                                               ▼
Functional Core  (core/<subdomain>/, core/common/) ◄────┘
```

- **`core/`**: Pure, total functions over immutable data. Zero I/O, zero clocks/randomness, zero logging, zero framework or wire-format knowledge.
- **`shell/` + `shell/ports/`**: Narrow role ports; coordinates `core/` and `platform/`. Never depends on `platform/` or Driving Adapters.
- **`platform/`**: OS/network/Cucumber/WireMock/storage adapters implementing `shell/ports/`. Normalizes nullable or throwing APIs at the edge.

## 2. The Humble Shell Law (~100% Pure Core) & Outward Guard

- ~100% of business logic, Gherkin slicing rules, parameter projection, validation, and state transitions live in `core/` (and `ui/core/` for the frontend) as pure functions or `step(State, Event) -> (NextState, List<Effect>)`.
- `shell/`, `platform/`, and Driving Adapters perform **only** four operations:
  1. **Parse** edge inputs into validated `core/` values or `Event`s.
  2. **Invoke** pure `core/` functions / `step(State, Event)`.
  3. **Swap & Interpret** — at most one immutable `AtomicReference<State>` swap plus executing returned `Effect`s via ports.
  4. **Render / Serialize** typed `core/` results to HTTP/SSE/UI output.
- **Outward Humble Shell Guard (Day-1 ArchUnit):** Enforce a stricter complexity ceiling on `shell/` and Driving Adapters than on `core/`, and ban mutable non-final domain fields in `shell/` and adapters outside a single `AtomicReference<State>` + injected ports.

## 3. State-Space Reduction & Algebraic Domain Modeling

- **Collapse Products into Sums:** Model lifecycle and visibility states as sum types (`sealed interface` / tagged unions) so illegal states are unrepresentable (e.g. `Hidden | Optional | Required`, `Idle | Running | Succeeded | Failed | Cancelled`).
- **Store Only Essential State:** Never store derived fields (`filteredScenarios`, `stepCount`, `allSelected`); compute them via pure selectors.
- **Harel Statecharts:** Scope ephemeral child state inside its parent variant so exiting the parent destroys it by construction. Merge interacting concerns into one state machine; keep independent concerns orthogonal.
- **The Anti-`if` Bug-Fix Law:** When a bug says *"X happened while in state Y"*, narrow the state space so `(state Y, event X)` cannot be represented instead of adding another `if (!isY)` guard.
- **Non-Null by Default & Confidentiality:** No `null` in `core/`; return `Result<T, DomainError>` for expected failures; wrap secrets in `Secret<T>` (never reveal in logs/diagnostics/URLs).

## 4. Presentation & 4-Bucket UI State Placement

Zero-NPM Vanilla ES6 frontend structured as **Single Domain Authority** (`ui/core/` pure `step(State, Event) -> (NextState, List<Effect>)` + Humble Renderer `ui/shell/`):

| Bucket | Legal Home | Never Put Here |
| :--- | :--- | :--- |
| **0. Derived Projections** | Pure `viewModel(state)` selectors | Any state object |
| **1. Native Platform / Layout** | HTML5 (`<dialog>`, `<details>`) & CSS | Application `State` |
| **2. Addressable Navigation** | `RouterPort` (URL query/hash, excluding `Secret<T>`) | Ephemeral memory |
| **3. User Preferences** | Orthogonal versioned `UiPrefs` (`StoragePort`) | Domain/page state |
| **4. Ephemeral Interaction** | Scoped inside active Page/Statechart variant (`RemoteData`, live SSE) | Global mutable state |

## 5. Golden Path Observability, Performance & Verification Parity

- **Build & Runtime Provenance:** Expose version, git SHA, build timestamp, and Java/OS via `/api/version` and a subtle UI badge.
- **Unified `TelemetryPort`:** `core/` never logs; `shell/`/`platform/` emit one Wide Structured Event per unit of work, RED + USE metrics (bounded label cardinality), and W3C `traceparent` spans behind a narrow `TelemetryPort` (CRLF-sanitized, zero raw secrets).
- **Redacted Flight Recorder:** Maintain an always-on bounded in-memory ring-buffer of `(Event, Timestamp, Error)` scrubbed through `Secret<T>` with a 1-click **"Copy Anonymized Diagnostic Report"** action.
- **Spec-to-Verification Parity & Perf/Leak Gates:** Every new endpoint, UI control, or state transition ships with behavioral tests; browser E2E tests fail loudly on any uncaught `console.error`, `pageerror`, or `404` static asset (including subpath deployments), plus Ring 3 repeat-cycle memory-leak and INP/CDP perf budgets.
- **Compile-Time Proof First (Concentric Rings):** Ring 0a incremental compile/typecheck → Ring 0b micro TDD test → Ring 1 static gates + Level 1–2 → Ring 2 Level 3 + `core/` mutation testing → Ring 3 browser E2E + WCAG + perf/leak gates.
