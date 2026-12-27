# Cucumber Explorer

A reusable Cucumber-JVM exploratory testing workbench that replays untouched API-driven Gherkin scenarios (full or partial prefixes) to build valid application state for human exploration.

## Language

**Catalog**:
The read-only index of Cucumber features and scenarios discovered from configured `.feature` sources.
_Avoid_: Suite, test list, repository

**Slice**:
A prefix `1..N` of a scenario's executable steps (with optional step or example overrides) synthesized in memory for a single **Run**.
_Avoid_: Partial test, truncated scenario, sub-scenario

**Run**:
A single execution of a scenario (full or **Slice**) with resolved **Run Parameter** values and a **Teardown** setting.
_Avoid_: Job, session, test execution

**Run Parameter**:
A consumer-declared, typed runtime input surfaced in the Web UI and exposed to step definitions through the **Run Context**.
_Avoid_: Env var, flag, preset

**Profile**:
A named bundle of default **Run Parameter** values configured by the consumer for one-click pre-filling in the Web UI.
_Avoid_: Preset, template, environment config

**Run Context**:
The **Run**-scoped handle read by consumer step definitions and hooks to inspect **Run Parameter** values, check **Teardown**, and record **Artifact**s.
_Avoid_: Scenario context, world, state bag

**Teardown**:
The post-**Run** disposal of test data performed by consumer hooks, enabled by default in CI and disabled by default during exploratory **Run**s so created state remains inspectable.
_Avoid_: Cleanup, after-hook

**Baseline**:
A declared, idempotent starting data state (such as zero open loans or claims) to which selected identities can be converged on demand or before a **Run**, independent of prior crashes or manual exploration.
_Avoid_: Rollback, wipe, clean-slate

**Artifact**:
A named output (copyable text value or clickable link) recorded by step definitions during a **Run** and displayed on the **Handoff Card**.
_Avoid_: Output, log, result

**Handoff Card**:
The structured summary of recorded **Artifact**s and execution outcome presented to the tester when a **Run** finishes.
_Avoid_: Report, summary panel
