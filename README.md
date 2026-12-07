# Cucumber Explorer

A reusable Cucumber-JVM exploratory testing workbench that replays untouched API-driven Gherkin scenarios — full or partial **Slice**s (`1..N`) — to build valid application state for human exploration.

## The Problem

Modern engineering teams often have fast, reliable API-driven Cucumber-JVM suites running in CI — yet manual exploratory testing, bug reproduction, and QA sign-off remain painfully disconnected:

- **Tedious manual setup:** Reaching step 9 of an order lifecycle or step 5 of a multi-step onboarding flow by hand eats up exploratory time before the actual investigation even begins.
- **Drifting sidecar collections:** Maintaining separate Postman or Bruno collections for QA setup inevitably drifts out of sync with production APIs and CI suites.
- **Impossible states:** Raw database seeding or ad-hoc mocking bypasses real domain validation and service boundaries, creating brittle or impossible states that hide real defects.
- **High-friction retrofits:** Most test platforms fail in mature Cucumber-JVM codebases because they demand editing `.feature` files, rewriting step definitions, adopting a new DSL, or pulling Spring Boot, Jackson, or Servlet containers onto a delicate test classpath.

## Our Mission

Turn your existing, untouched API-driven Cucumber-JVM suite into a self-service exploratory state workbench:

- **Slice any scenario (`1..N`):** Execute a full scenario or stop at any step prefix in memory, with on-the-fly `DataTable`, `DocString`, and typed **Run Parameter** overrides — without touching a single `.feature` file.
- **Real state transitions only:** Replay your actual CI step definitions against real services so every exploratory session starts from a valid, production-faithful state.
- **Instant human handoff:** Capture copyable **Artifact**s (IDs, tokens, emails) and clickable deep links on a structured **Handoff Card**, with **Teardown** disabled by default so created state stays alive to inspect.
- **Zero-invasion, zero-framework retrofit:** Drop `cucumber-explorer` into `src/test/`, add one bridge hook and a 1-line teardown guard, and ship — with zero Spring, Jackson, Servlet, Jetty, Undertow, or Logback lock-in.

## How It Compares to Other Tools

| Tool | Reuses untouched Cucumber-JVM `.feature` & step defs | Partial Scenario **Slice** (`1..N`) in memory | Real API state transitions (zero drift) | Exploratory **Handoff Card** & live UI | Zero-framework drop-in retrofit |
| --- | :---: | :---: | :---: | :---: | :---: |
| **Cucumber Explorer** | **Yes** | **Yes** | **Yes** | **Yes** | **Yes** (JDK `HttpServer`, zero Spring/Jackson) |
| **Chutney** | No (own JSON/Kotlin/Java DSL) | No | Yes | Web runner UI | No (standalone server + own runner) |
| **Karate** | No (Karate Gherkin DSL, not Cucumber-JVM glue) | No | Yes | HTML reports only | No (requires rewriting steps in Karate) |
| **CucumberStudio / Xray / Testomat.io** | Syncs `.feature` files for test management | No | CI-only execution | Test management / reporting | No (SaaS/server platform, not a local state builder) |
| **FitNesse** | No (wiki tables + Slim/Fit fixtures) | No | Yes (via custom fixtures) | Wiki UI | No (separate fixture architecture) |
| **Postman / Bruno** | No (separate request collections) | Manual folder selection | Drifts from Cucumber CI suite | Request/response viewer | No (duplicate maintenance) |
| **Synthetic TDaaS (GenRocket / Tonic)** | No | No | No (synthetic / masked DB data) | Data generation UI | No (heavy data-pipeline setup) |

## Architecture

- **Zero-framework core (`cucumber-explorer`):** Embedded JDK `HttpServer` + virtual threads + SSE live streaming + Zero-NPM Vanilla ES6 Workbench UI. Zero Spring, Jackson, Servlet, Jetty, Undertow, or Logback runtime dependencies.
- **Tiny API surface (`cucumber-explorer-api`):** `ExplorerContext`, `RunContext`, `RunParameter`, `ParameterResolver`, `Profile`, `Artifact`, and `Secret<T>`.
- **Optional Logback bridge (`cucumber-explorer-logback`):** `ExplorerLogbackAppender` streams per-**Run** SLF4J logs with zero overhead when inactive and zero cross-talk between concurrent **Run**s.
- **FCIS + Hexagonal + Humble Shell:** ~100% pure core (`explorer.core.*` and `ui/core/`), enforced by ArchUnit, SpotBugs, ErrorProne + NullAway, PMD/CPD, Spotless, Closure Compiler JSDoc checks, and mutation testing.

## Quickstart (`examples/`)

Run all 3 untouched `.feature` files in standard CI mode (no Explorer active, **Teardown** enabled):

```bash
./gradlew :examples:test
```

Launch the interactive Cucumber Explorer workbench + in-process dummy portal:

```bash
./gradlew :examples:explorer
```

Then open `http://127.0.0.1:8080` to browse the **Catalog**, pick a scenario or partial **Slice**, edit `DataTable` rows or `DocString` payloads, apply a **Profile** (`Local (Mocked)` or `QA Integrated — Household A`), run with **Teardown** disabled, and click the **Handoff Card** deep links into the in-process portal (`http://127.0.0.1:8095`).

## 5-Step Zero-Invasion Retrofit Guide

1. **Add test dependencies:** Add `io.github.mattiasgreen:cucumber-explorer` (and optionally `io.github.mattiasgreen:cucumber-explorer-logback`) to your existing Cucumber test module — keep `.feature` files and step definitions untouched in `src/test/`.
2. **Add one bridge hook (`ExplorerBridgeHooks`):**
   - `@Before(order = 0)` reads `ExplorerContext.current()` (`isActive()`, `stringParam`, `listParam`, `paramsWithPrefix`, `secretParam`) and populates your existing DI/PicoContainer `TestDataContext`.
   - `@After(order = Integer.MAX_VALUE)` publishes copyable values and clickable portal links via `record(...)` / `recordLink(...)` to the **Handoff Card**.
3. **Add a 1-line teardown guard (`TeardownHooks`):**
   ```java
   if (!ExplorerContext.current().isTeardownEnabled()) {
       return;
   }
   ```
   CI keeps `isTeardownEnabled() == true`; exploratory **Run**s default to `false` so created state remains inspectable.
4. **Add a consumer bootstrap (`ExplorerMain`):** Register `.features(...)`, `.glue(...)`, typed `RunParameter`s / `ParameterResolver`s (global, tag-scoped, step-text, or dynamic `DataTable`), and named **Profile**s.
5. **Add a Gradle `JavaExec` task on `sourceSets.test.runtimeClasspath`:** Launch directly via `./gradlew :your-module:explorer` without moving any code out of `src/test/`.

## CI-to-QA Container Recipe

Package your CI-verified test runtime classpath + feature resources right after `:test` passes:

```bash
./gradlew :examples:test :examples:explorerDist
docker build -f examples/Dockerfile -t cucumber-explorer-examples:local examples
docker run --rm -p 8080:8080 -p 8095:8095 \
  -e EXPLORER_BIND_HOST=0.0.0.0 \
  -e EXPLORER_ALLOWED_HOSTS=localhost:8080,127.0.0.1:8080 \
  -e PORTAL_BIND_HOST=0.0.0.0 \
  cucumber-explorer-examples:local
```

When binding to `0.0.0.0` (e.g., behind a QA ingress), always set `EXPLORER_ALLOWED_HOSTS` (and never expose Explorer publicly without network/auth controls).
