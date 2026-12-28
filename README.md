# Cucumber Explorer

A reusable Cucumber-JVM workbench that turns your untouched, API-driven Gherkin scenarios — full or partial **Slice**s (`1..N`) — into an interactive **Domain Playground** for exploratory testing, live demos, onboarding, end-user training, and UX reviews.

## The Problem

Modern engineering teams invest heavily in fast, reliable API-driven Cucumber-JVM suites running in CI — yet that investment stays locked inside JUnit logs while the rest of the organization struggles with state setup:

- **Tedious manual setup:** Reaching step 9 of an order lifecycle or step 5 of a multi-step onboarding flow by hand eats up exploratory, demo, and training time before the real work even begins.
- **Drifting sidecar collections:** Maintaining separate Postman or Bruno collections for QA setup inevitably drifts out of sync with production APIs and CI suites.
- **Impossible states:** Raw database seeding or ad-hoc mocking bypasses real domain validation and service boundaries, creating brittle or impossible states that hide real defects.
- **Stale docs & fragile training sandboxes:** Onboarding wikis go out of date, sprint demos break when someone touches a shared demo account, and trainers spend hours hand-staging practice cases for new support agents or operations staff.
- **High-friction retrofits:** Most test platforms fail in mature Cucumber-JVM codebases because they demand editing `.feature` files, rewriting step definitions, adopting a new DSL, or pulling Spring Boot, Jackson, or Servlet containers onto a delicate test classpath.

## Our Mission: One Living Specification, Six Uses

Multiply the ROI of your existing, untouched Cucumber-JVM suite by making every scenario a reusable, 1-click state builder across the entire organization:

| Use Case | How Teams Use Cucumber Explorer |
| --- | --- |
| **CI Regression Automation** | Keep running the exact same untouched `.feature` files and step definitions in JUnit/CI (`ExplorerContext` is a zero-cost no-op in CI). |
| **Exploratory QA & Bug Repro** | Reset to **Baseline**, run **Slice `1..N`** (e.g., before payment or after support reply), tweak `Examples`/`DataTable`/`DocString` inputs, inspect real state via the **Handoff Card**, and paste a shareable repro URL into Jira or Slack. |
| **Live Sprint Demos** | Stage realistic, production-faithful demo cases in seconds right before a stakeholder review — no more fragile, hand-prepped demo accounts. |
| **Onboarding & Domain Education** | New engineers, testers, and PMs browse the living **Catalog**, stop at steps `1..3`, `1..5`, `1..8`, inspect real API/SLF4J logs and UI state at each milestone, and learn complex multi-service workflows hands-on. |
| **End-User & Operations Training** | Embed deep-linked Cucumber Explorer URLs directly in training guides (*"Click here to stage a 3-child claim awaiting receipt review"*) so trainees spin up realistic mid-workflow cases on their own training identities and **manually complete the remaining steps in the real UI**. |
| **UX & Design Reviews** | Designers trigger exact edge-case states (1 vs. 5 insured children, awaiting spouse co-signature, partial failure) and review the real UI directly without asking backend developers to hack database rows. |

All built on four core principles:

- **Slice any scenario (`1..N`):** Execute a full scenario or stop at any step prefix in memory, with on-the-fly `Examples`, `DataTable`, and `DocString` overrides — without touching a single `.feature` file.
- **Real state transitions only:** Replay your actual CI step definitions against real services so every session starts from a valid, production-faithful state.
- **URL-addressable & stateless:** Every scenario, stop step `N`, and non-secret parameter lives in the URL — bookmarkable and embeddable in onboarding wikis, training manuals, and bug tickets, backed by declarative **Baseline** convergence instead of stateful server ledgers.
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

## Domain Model

Cucumber Explorer is built around ten canonical concepts (defined formally in [GLOSSARY.md](GLOSSARY.md) and enforced mechanically by ArchUnit):

```mermaid
flowchart LR
    F[".feature Files (untouched)"] --> C["Catalog"]
    C -->|"pick Scenario + stop step 1..N\n+ Examples / DataTable / DocString overrides"| S["Slice"]
    P["Profile (optional pre-fill)"] --> RP["Run Parameters\n(Global, Tag, Step-Text, DataTable)"]
    S -->|"ParameterResolver"| RP
    RP -->|"optional pre-run or on-demand"| B["Baseline\n(idempotent starting state)"]
    S --> R["Run"]
    RP --> R
    B -.->|"converges identities before Run"| R
    R -->|"binds Run-scoped"| RC["Run Context\n(ExplorerContext.current)"]
    RC -->|"reads params, checks Teardown"| SD["Existing Cucumber Step Defs\n& Bridge Hooks"]
    SD -->|"optional @After disposal\n(off by default in Explorer)"| T["Teardown"]
    SD -->|"record() / recordLink()"| A["Artifacts"]
    A --> H["Handoff Card\n(copyable IDs & deep links)"]
```

- **Catalog** — Read-only index of Cucumber features, rules, and scenarios discovered from configured `.feature` sources (surfacing syntax errors gracefully without crashing).
- **Slice** — An in-memory prefix (`1..N`) of a scenario's unified executable steps (including `Background`s), with optional `Examples`, `DataTable`, and `DocString` overrides and all inherited tags preserved.
- **Run Parameter** & **Profile** — Typed runtime inputs (`STRING`, `BOOLEAN`, `SINGLE_SELECT`, `MULTI_SELECT`, `STRING_LIST`, `SECRET`) resolved dynamically against the active **Slice**, optionally pre-filled in one click by a named **Profile**.
- **Baseline** — A declared, idempotent starting data state (e.g., zero open loans or claims) to which selected identities can be converged on demand or before a **Run** via `BaselineCallback`.
- **Run** & **Run Context** — A single execution of a full scenario or **Slice**, exposing **Run**-scoped parameter values, **Teardown** status, logging, and **Artifact** recording through `ExplorerContext.current()`.
- **Teardown** — Post-**Run** disposal in consumer `@After` hooks (`true` by default in CI; `false` by default in Explorer so created state stays alive to inspect).
- **Artifact** & **Handoff Card** — Named copyable values and clickable deep links recorded during a **Run** and presented to the tester on completion (or partial failure).

### Architecture Decision Records

- [ADR 0001 — Static `ExplorerContext.current()` Accessor with Safe CI Defaults](docs/adr/0001-static-explorer-context-with-ci-defaults.md)
- [ADR 0002 — Embedded JDK `HttpServer` and Pure-Java JSON Codec (Zero Framework Runtime Dependencies)](docs/adr/0002-embedded-jdk-httpserver-zero-framework-deps.md)
- [ADR 0003 — Declarative Baseline Convergence Over Imperative Teardown](docs/adr/0003-declarative-baseline-over-imperative-teardown.md)

## Architecture

- **Tiny zero-dep API (`cucumber-explorer-api`):** Zero transitive dependencies (`ExplorerContext`, `RunContext`, `RunParameter`, `ParameterResolver`, `Profile`, `BaselineCallback`, `Artifact`, `Secret<T>`, `ExplorerLogBridge`). Safe on every CI classpath.
- **Zero-framework engine & UI (`cucumber-explorer`):** Embedded JDK `HttpServer` + virtual threads + SSE live streaming + internal pure-Java JSON codec + Zero-NPM Vanilla ES6 Workbench UI. Zero Spring, Jackson, Servlet, Jetty, Undertow, or Logback runtime dependencies.
- **Optional Logback bridge (`cucumber-explorer-logback`):** `ExplorerLogbackAppender` streams per-**Run** SLF4J logs with zero overhead when inactive and zero cross-talk between concurrent **Run**s.
- **Java Compatibility:** Published library modules target **Java 21 LTS** bytecode (`--release 21`) and work with **Cucumber-JVM 7.x** across PicoContainer, `cucumber-spring`, `cucumber-guice`, and no-DI suites.

## Quickstart (`examples/`)

Run all 3 untouched `.feature` files in standard CI mode (no Explorer active, **Teardown** enabled):

```bash
./gradlew :examples:test
```

Launch the interactive Cucumber Explorer workbench + in-process dummy portal:

```bash
./gradlew :examples:explorer
```

Open **`http://127.0.0.1:8090`** to browse the **Catalog**, pick a scenario or partial **Slice**, edit `DataTable` rows or `DocString` payloads, apply a **Profile** (`Local (Mocked)` or `QA Integrated — Household A`), run with **Teardown** disabled, and click the **Handoff Card** deep links into the in-process portal (`http://127.0.0.1:8095`).

---

## Using Cucumber Explorer in an Existing Project

You do **not** need to move `.feature` files out of `src/test/`, edit any Gherkin, or rewrite your existing step definition classes. Existing Cucumber suites typically share state across steps via a DI-injected `TestDataContext` (PicoContainer, Spring `@ScenarioScope`, or Guice) — Cucumber Explorer plugs into that exact pattern via **one bridge hook** and **one bootstrap class**.

### Step 1 — Add Dependencies (Keep `src/test/` Untouched)

#### Gradle (Kotlin DSL)

```kotlin
dependencies {
    // Engine + embedded JDK HttpServer + Web UI (transitively includes cucumber-explorer-api)
    testImplementation("io.github.mattiasgreen:cucumber-explorer:0.1.0-SNAPSHOT")

    // Optional: stream per-Run SLF4J logs when your project uses Logback
    testImplementation("io.github.mattiasgreen:cucumber-explorer-logback:0.1.0-SNAPSHOT")
}
```

*(If you have a shared glue module that shouldn't pull in the web server, depend only on `io.github.mattiasgreen:cucumber-explorer-api:0.1.0-SNAPSHOT` — it has **zero transitive dependencies**.)*

#### Maven

```xml
<dependency>
  <groupId>io.github.mattiasgreen</groupId>
  <artifactId>cucumber-explorer</artifactId>
  <version>0.1.0-SNAPSHOT</version>
  <scope>test</scope>
</dependency>

<!-- Optional: per-Run SLF4J log streaming for Logback -->
<dependency>
  <groupId>io.github.mattiasgreen</groupId>
  <artifactId>cucumber-explorer-logback</artifactId>
  <version>0.1.0-SNAPSHOT</version>
  <scope>test</scope>
</dependency>
```

*(Until published to Maven Central, run `./gradlew publishToMavenLocal` in this repo and add `mavenLocal()` to your build.)*

---

### Step 2 — Bridge Your Existing `TestDataContext` (One File, Zero Step-Def Edits)

Instead of touching dozens of step definition classes, add **one** hook class in your glue package that injects your existing scenario-scoped `TestDataContext` and maps both directions:

```java
package com.acme.acceptance.steps;

import explorer.api.ExplorerContext;
import explorer.api.RunContext;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import java.util.List;
import java.util.Map;

public class ExplorerBridgeHooks {

    private final TestDataContext context; // your existing PicoContainer / Spring / Guice bean

    public ExplorerBridgeHooks(TestDataContext context) {
        this.context = context;
    }

    @Before(order = 0) // runs before existing @Before hooks and all steps
    public void applyExplorerParameters() {
        RunContext run = ExplorerContext.current();
        if (!run.isActive()) {
            return; // 1-line no-op in CI!
        }

        context.setEnvironment(run.stringParam("environment", "local"));
        context.setMode(run.stringParam("mode", "mocked"));
        context.setMockServices(run.listParam("mockServices", List.of()));
        run.secretParam("apiToken").ifPresent(secret -> context.setApiToken(secret.reveal()));

        // Domain identity bindings (only override if provided by the tester)
        run.stringParam("customerId").ifPresent(context::setCustomerId);
        run.stringParam("spouseCustomerId").ifPresent(context::setSpouseCustomerId);

        // Dynamic DataTable-derived params (e.g. childId.Alice -> "DEP-201")
        Map<String, String> childIds = run.paramsWithPrefix("childId.");
        if (!childIds.isEmpty()) {
            context.setChildIds(childIds);
        }
    }

    @After(order = Integer.MAX_VALUE) // runs last, even when a step fails mid-way
    public void publishHandoffCard() {
        RunContext run = ExplorerContext.current();
        if (!run.isActive()) {
            return;
        }

        if (context.customerId() != null) {
            run.record("Customer ID", context.customerId());
        }
        if (context.claimId() != null) {
            run.record("Claim ID", context.claimId());
            run.recordLink("Open Claim Portal", portalUrl("/claims/" + context.claimId()));
        }
    }
}
```

**Why CI stays 100% unchanged:** Outside Cucumber Explorer (e.g. `./gradlew test` or `mvn test`), `ExplorerContext.current()` returns a safe default where `isActive() == false`, `isTeardownEnabled() == true`, parameter lookups return `Optional.empty()` (no hidden system-property reads), and `record(...)` / `log(...)` are fast no-ops.

---

### Step 3 — Guard Your Existing Teardown Hook (1 Line)

In whatever `@After` hook currently deletes or releases test data at the end of a CI scenario:

```java
@After
public void cleanUpTestData() {
    if (!ExplorerContext.current().isTeardownEnabled()) {
        return; // Explorer defaults to false so created state stays alive to inspect
    }
    // existing CI cleanup logic...
}
```

In CI, `isTeardownEnabled()` is always `true`. In the Explorer UI, it defaults to `false` (unchecked) and can be toggled on per **Run**.

#### Why Declarative Baseline Beats Imperative Teardown

Post-**Run** `@After` **Teardown** (`isTeardownEnabled()`) only knows how to dispose of what a single scenario just created — it cannot recover from crashed **Run**s, failed `@After` hooks, or manual edits a tester made in the portal. Instead of maintaining a stateful rollback ledger, Cucumber Explorer models state preparation as **declarative, idempotent Baseline convergence** (`BaselineCallback`): given the selected identities, converge them to a declared starting state (such as zero open loans or claims). You can invoke **Reset to Baseline** anytime on demand, or check **Reset to Baseline before Run** (unchecked by default so you can freely chain scenarios on top of existing state when exploring).

---

### Step 4 — Create Your Bootstrap Class (`ExplorerMain.java`)

Add a single `main()` class in `src/test/java/` configuring your `.feature` roots, glue packages, **Run Parameter**s, dynamic `ParameterResolver`s, **Profile**s, and optional stateless `BaselineCallback`:

```java
package com.acme.acceptance;

import explorer.CucumberExplorer;
import explorer.api.ParameterResolver;
import explorer.api.Profile;
import explorer.api.RunParameter;
import explorer.api.StepDescriptor;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ExplorerMain {

    public static void main(String[] args) throws IOException {
        CucumberExplorer.builder()
                .features("classpath:features")      // or filesystem path(s)
                .glue("com.acme.acceptance.steps")

                // 1. Global execution controls (always shown)
                .parameter(RunParameter.singleSelect("environment", "local", "qa", "staging")
                        .label("Environment")
                        .defaultValue("local")
                        .required()
                        .build())
                .parameter(RunParameter.singleSelect("mode", "mocked", "integrated")
                        .label("Execution Mode")
                        .defaultValue("mocked")
                        .required()
                        .build())
                .parameter(RunParameter.multiSelect("mockServices", "payment", "credit-bureau", "email")
                        .label("Mocked Services")
                        .defaultValue(List.of("payment", "credit-bureau"))
                        .visibleWhen("mode", "mocked") // hidden automatically in integrated mode
                        .build())
                .parameter(RunParameter.secret("apiToken")
                        .label("API Token")
                        .description("Redacted in logs, diagnostics, URLs, and Recent Runs")
                        .build())

                // 2. Step-text scoped parameters (appear ONLY when matching step is in Slice 1..N)
                .parameterResolver(RunParameter.string("customerId")
                        .label("Primary Customer ID")
                        .requiredWhen("mode", "integrated")
                        .whenStepMatches("(?i)customer|applicant|policyholder"))
                .parameterResolver(RunParameter.string("spouseCustomerId")
                        .label("Spouse Customer ID")
                        .requiredWhen("mode", "integrated")
                        .whenStepMatches("(?i)\\bspouse\\b"))

                // 3. Tag-scoped parameters (inherit Feature + Rule + Scenario + Examples tags)
                .parameterResolver(RunParameter.singleSelect("payoutCurrency", "SEK", "EUR", "NOK")
                        .label("Payout Currency")
                        .defaultValue("SEK")
                        .whenAnyTag("@reimbursement"))

                // 4. Dynamic N-ary DataTable resolver (e.g. 1..5 children -> per-row inputs)
                .parameterResolver(householdChildrenResolver())

                // 5. Optional named Profiles (one-click form pre-fill in the UI)
                .profile(new Profile(
                        "qa-household-a",
                        "QA Integrated — Household A",
                        "Reserved QA household identities",
                        Map.of(
                                "environment", "qa",
                                "mode", "integrated",
                                "customerId", "CUST-QA-1001",
                                "spouseCustomerId", "CUST-QA-1002",
                                "childId.Alice", "DEP-QA-201")))

                // 6. Optional stateless Baseline convergence callback (enables "Reset to Baseline" & pre-run toggle)
                .baselineCallback(ctx -> {
                    // Idempotently converge selected identities to Baseline (e.g., zero open loans/claims)
                    // and report a summary back to the UI:
                    ctx.record("Baseline Summary", "Converged selected identities to Baseline");
                })

                // 7. Optional: set to 1 if your suite uses @DirtiesContext or a static Guice Injector
                .maxConcurrentRuns(4)
                .startAndBlock();
    }

    private static ParameterResolver householdChildrenResolver() {
        return slice -> {
            List<RunParameter> params = new ArrayList<>();
            for (StepDescriptor step : slice.stepsMatching("(?i)insured children")) {
                for (Map<String, String> row : step.dataTableRows()) {
                    String name = row.getOrDefault("name", "").trim();
                    if (!name.isEmpty()) {
                        params.add(RunParameter.string("childId." + name)
                                .label("Child ID (" + name + ")")
                                .requiredWhen("mode", "integrated")
                                .build());
                    }
                }
            }
            return params;
        };
    }
}
```

#### Available Parameter Types
| Type | UI Control | `RunContext` Getter |
| --- | --- | --- |
| `RunParameter.string(...)` | Text input (optional `.pattern(regex)`) | `stringParam(name)` |
| `RunParameter.bool(...)` | Checkbox toggle | `booleanParam(name)` |
| `RunParameter.singleSelect(...)` | Dropdown | `stringParam(name)` |
| `RunParameter.multiSelect(...)` | Checkbox pills | `listParam(name)` |
| `RunParameter.stringList(...)` | Comma/newline list (e.g. identity rosters) | `listParam(name)` |
| `RunParameter.secret(...)` | Password input (never in URL/logs/diagnostics) | `secretParam(name)` (`Secret<String>`) |

---

### Step 5 — Stream Live Per-Run Logs (Optional)

Cucumber's `scenario.log(...)` messages and `ExplorerContext.current().log(...)` are captured automatically on every **Run**.

If your project uses **Logback** and you also want your Java/SLF4J logs streamed live to the UI (strictly isolated per concurrent **Run**), add `ExplorerLogbackAppender` to `src/test/resources/logback-test.xml`:

```xml
<configuration>
  <appender name="STDOUT" class="ch.qos.logback.core.ConsoleAppender">
    <encoder>
      <pattern>%d{HH:mm:ss.SSS} %-5level [%thread] %logger{36} - %msg%n</pattern>
    </encoder>
  </appender>

  <appender name="EXPLORER" class="explorer.logback.ExplorerLogbackAppender" />

  <root level="INFO">
    <appender-ref ref="STDOUT" />
    <appender-ref ref="EXPLORER" />
  </root>
</configuration>
```

*(Using Log4j2 or JUL instead? Call `ExplorerLogBridge.emit(level, loggerName, message)` from a 5-line custom appender/handler — it's a fast no-op outside an active **Run**.)*

---

### Step 6 — Concurrency & Child-Thread Propagation

`ExplorerContext.current()` is backed by an `InheritableThreadLocal` cleared in `finally` at the end of every **Run**:

- **Virtual threads / newly spawned child threads** (`Thread.ofVirtual().start(...)`, `Executors.newVirtualThreadPerTaskExecutor()`): inherit the active **Run Context** automatically.
- **Shared/pooled thread executors** (`ForkJoinPool.commonPool()`, fixed thread pools): wrap tasks with `run.wrap(Runnable)` or `run.wrap(Callable)` (or capture `RunContext` on the step thread) so child tasks see the right **Run Context** and record **Artifact**s safely.
- **Non-thread-safe suites** (Spring `@DirtiesContext`, non-thread-safe singletons, or a cached static Guice `Injector` using `SequentialScenarioScope`): set `.maxConcurrentRuns(1)` on `CucumberExplorer.builder()`.

---

### Step 7 — Run Locally Directly Against `src/test/`

#### Gradle (`build.gradle.kts`)

```kotlin
tasks.register<JavaExec>("explorer") {
    group = "verification"
    description = "Launch Cucumber Explorer against src/test/."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.acme.acceptance.ExplorerMain")
}
```

Launch with:

```bash
./gradlew explorer
```

Then open **`http://127.0.0.1:8090`**.

#### Maven

```bash
mvn test-compile exec:java \
  -Dexec.classpathScope=test \
  -Dexec.mainClass=com.acme.acceptance.ExplorerMain
```

---

### Step 8 — Deploy to QA from CI (Container Recipe)

Package your CI-verified `src/test/` runtime classpath + `.feature` resources right after `:test` passes so the deployed QA workbench is guaranteed to match verified step definitions with zero drift.

#### Environment Variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `EXPLORER_BIND_HOST` | `127.0.0.1` | Bind address (`0.0.0.0` inside Docker/Kubernetes). |
| `EXPLORER_PORT` | `8090` | HTTP/SSE listen port. |
| `EXPLORER_ALLOWED_HOSTS` | *(loopback only)* | Comma-separated allowed `Host` / `Origin` values when binding non-loopback (e.g., `explorer.qa.internal,localhost:8090`). |

#### Example Build & Run (`examples/`)

```bash
./gradlew :examples:test :examples:explorerDist
docker build -f examples/Dockerfile -t cucumber-explorer-examples:local examples
docker run --rm -p 8090:8090 -p 8095:8095 \
  -e EXPLORER_BIND_HOST=0.0.0.0 \
  -e EXPLORER_PORT=8090 \
  -e EXPLORER_ALLOWED_HOSTS=localhost:8090,127.0.0.1:8090 \
  -e PORTAL_BIND_HOST=0.0.0.0 \
  cucumber-explorer-examples:local
```

- **Readiness / Health Probe:** `GET /health` (`200 OK` `{"status":"UP"}`)
- **Build Provenance:** `GET /api/version` (`version`, `gitSha`, `buildTime`, `javaVersion`, `os`)
- **Subpath Ingress Support:** All UI assets and API calls use relative `./` paths, so mounting behind a reverse proxy (e.g., `https://qa.internal/explorer/`) works out of the box.
- **Security Note:** Cucumber Explorer intentionally ships without built-in auth/RBAC. When binding `0.0.0.0`, always set `EXPLORER_ALLOWED_HOSTS` and keep the container behind your internal QA network or SSO proxy.

---

### Day-to-Day Exploratory Workflow in the UI

1. **Find & Slice:** Search the **Catalog** by name or `@tag`, select a scenario, and click any step `1..N` to set the stop boundary (previewing the synthesized in-memory `.feature` **Slice** live).
2. **Tweak & Pre-Fill:** Override `Scenario Outline` `Examples` columns, add/remove/edit `DataTable` rows (e.g., 1–5 children), edit `DocString` payloads, or click a **Profile** to pre-fill your personal QA roster.
3. **Run & Inspect:** Click **Run Slice** (with **Teardown** unchecked by default), watch live step progress and per-**Run** logs stream over SSE, and open the target portal directly from the **Handoff Card** (even if a step fails mid-way, partial **Artifact**s and the stack trace are preserved).
4. **Bookmark & Share:** Use **Copy Shareable URL** to bookmark a setup or embed a 1-click link in onboarding docs, training guides, or Jira tickets (`SECRET` parameters are never written to the URL).
5. **Reset to Baseline Anytime:** Click **Reset to Baseline** (confirmed via a `<dialog>` showing active non-secret parameters), optionally check **Reset to Baseline before Run** for a fresh starting state (unchecked by default for exploratory chaining), or use **Recent Runs** (stored locally in your browser, zero secrets) to reload or reset a prior run's identities to **Baseline**.

---

## Roadmap

Capabilities intentionally deferred beyond v1 to keep the core lean and stateless:

- **Run Chaining & Export Chain as `.feature`:** Chain multiple exploratory **Run**s on the same identities (without resetting to **Baseline**) to probe longitudinal cross-lifecycle bugs, then export the recorded chain as a ready-to-commit Gherkin regression scenario.
- **Rich Gherkin Narrative Rendering:** Render multi-line Markdown descriptions on `Feature`, `Rule`, and `Scenario` blocks inside the Workbench UI so scenarios double as interactive onboarding lessons and end-user training guides.
- **Opt-In `@RequiresParameter` Step-Def Discovery:** Co-located Java annotations on step definitions as an optional complement to AST-only `ParameterResolver`.
- **Inline Step-Text Overrides:** Safe editing of inline step arguments beyond `Examples`, `DataTable`, and `DocString`.
