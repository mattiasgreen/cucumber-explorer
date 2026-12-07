---
status: accepted
---

# Static `ExplorerContext.current()` Accessor with Safe CI Defaults

Consumer step definitions and hooks read the active **Run Context** via a static `ExplorerContext.current()` accessor backed by an `InheritableThreadLocal` (plus explicit `wrap(...)` propagation helpers for pooled executors and a thread-safe **Artifact** collector) rather than DI-specific adapter modules. When invoked outside `cucumber-explorer` (such as normal CI JUnit runs), `ExplorerContext.current()` returns a safe default (**Teardown** enabled, empty **Run Parameter**s with no hidden property lookup, and no-op **Artifact** recording).

## Considered Options

- **DI-specific adapter modules (PicoContainer, Spring, Guice):** Cleaner constructor injection, but requires maintaining multiple DI modules, risks colliding with custom consumer `ObjectFactory` configurations, and forces CI test suites to wire dummy beans even when `cucumber-explorer` is not running.
- **Plain `ThreadLocal`:** Works across DI backends, but silently drops the **Run Context** when step definitions fan out work onto child virtual threads.
- **Static `ExplorerContext.current()` with `InheritableThreadLocal` + `wrap(...)` helpers (chosen):** Zero DI-adapter surface, works identically across PicoContainer, Spring, Guice, and no-DI suites, propagates automatically to newly spawned virtual threads, and requires zero CI wiring.

## Consequences

- Consumer step definitions can call `ExplorerContext.current()` unconditionally in both CI and exploratory **Run**s without breaking CI or requiring `cucumber-explorer` to be started.
- Step authors using shared platform thread pools (e.g., `ForkJoinPool.commonPool()`) must pass the captured **Run Context** or wrap tasks via `runContext.wrap(...)`, which must be clearly documented.
- **Run Context** is cleared in a `finally` block at the end of every **Run** to prevent leaks across executions.
