package explorer.core.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.api.Artifact;
import explorer.api.RunParameter;
import explorer.core.catalog.Catalog;
import explorer.core.catalog.CatalogIndexer;
import explorer.core.catalog.FeatureText;
import explorer.core.catalog.SliceOverrides;
import explorer.core.telemetry.RunTelemetryEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class RunStateMachineTest {

    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-01-01T10:00:02Z");
    private static final Instant T2 = Instant.parse("2026-01-01T10:00:05Z");
    private static final String TRACE = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final RunMetadata META =
            new RunMetadata("run-1", TRACE, "features/loan.feature", "Approve loan", 2, false);

    @Test
    void happyPathTransitionsIdleToRunningToSucceeded() {
        RunState state = RunState.Idle.INSTANCE;
        RunEvent.RunStarted started = META.toStartedEvent(T0);
        assertEquals("run_started", started.eventType());

        state = RunStateMachine.step(state, started);
        RunState.Running running = assertInstanceOf(RunState.Running.class, state);
        assertEquals("run-1", running.runId());
        assertEquals(T0, running.startedAt());

        RunEvent.StepStarted s1Start = new RunEvent.StepStarted("run-1", 1, "Given", "a customer", T0);
        assertEquals("step_started", s1Start.eventType());
        state = RunStateMachine.step(state, s1Start);
        assertEquals(StepStatus.RUNNING, ((RunState.Running) state).steps().get(0).status());

        RunEvent.StepFinished s1End =
                new RunEvent.StepFinished("run-1", 1, "Given", "a customer", StepStatus.PASSED, 42L, "", "", T1);
        assertEquals("step_finished", s1End.eventType());
        state = RunStateMachine.step(state, s1End);
        assertEquals(1, ((RunState.Running) state).steps().size());
        assertEquals(StepStatus.PASSED, ((RunState.Running) state).steps().get(0).status());
        assertEquals(42L, ((RunState.Running) state).steps().get(0).durationMs());

        RunEvent.StepFinished s2End =
                new RunEvent.StepFinished("run-1", 2, "When", "submitting", StepStatus.PASSED, 10L, "", "", T1);
        state = RunStateMachine.step(state, s2End);
        assertEquals(2, ((RunState.Running) state).steps().size());

        RunEvent.LogLine log = new RunEvent.LogLine("run-1", "INFO", "demo\r\nlogger", "hello\nworld", T1);
        assertEquals("log_line", log.eventType());
        assertEquals("demo  logger", log.logger());
        assertEquals("hello world", log.message());
        state = RunStateMachine.step(state, log);
        assertEquals(1, ((RunState.Running) state).logs().size());

        Artifact art = new Artifact.Value("Customer ID", "CUST-9");
        RunEvent.RunFinished finished = new RunEvent.RunFinished("run-1", true, "", List.of(art), T2);
        assertEquals("run_finished", finished.eventType());
        state = RunStateMachine.step(state, finished);

        RunState.Succeeded succeeded = assertInstanceOf(RunState.Succeeded.class, state);
        assertEquals(T0, succeeded.startedAt());
        assertEquals(T2, succeeded.finishedAt());
        assertEquals(2, succeeded.steps().size());
        assertEquals(1, succeeded.logs().size());
        assertEquals(List.of(art), succeeded.artifacts());

        RunTelemetryEvent telemetry = RunStateMachine.buildCompletionTelemetry(META, succeeded, 0, 4);
        assertEquals("SUCCEEDED", telemetry.outcome());
        assertEquals(5000L, telemetry.durationMs());
        assertEquals(new RunTelemetryEvent.StepCounts(2, 0, 0), telemetry.stepCounts());
        assertEquals(1, telemetry.artifactCount());
        assertEquals("", telemetry.errorSummary());
    }

    @Test
    void failedAndCancelledTransitionsPreservePartialArtifactsAndTelemetry() {
        RunState running = RunStateMachine.step(
                RunState.Idle.INSTANCE,
                new RunEvent.RunStarted("run-1", "features/loan.feature", "Approve loan", 2, true, TRACE, T0));
        running = RunStateMachine.step(
                running,
                new RunEvent.StepFinished("run-1", 1, "Given", "step 1", StepStatus.FAILED, 12L, "boom", "trace", T1));
        running = RunStateMachine.step(
                running,
                new RunEvent.StepFinished("run-1", 2, "Then", "step 2", StepStatus.SKIPPED, 0L, "", "", T1));

        Artifact partial = new Artifact.Link("Loan", "https://example.test/loan/1");
        RunState failedState = RunStateMachine.step(
                running, new RunEvent.RunFinished("run-1", false, "boom", List.of(partial), T2));
        RunState.Failed failed = assertInstanceOf(RunState.Failed.class, failedState);
        assertEquals("boom", failed.errorMessage());
        assertEquals(List.of(partial), failed.artifacts());

        RunTelemetryEvent failedTelemetry = RunStateMachine.buildCompletionTelemetry(META, failed, 1, 4);
        assertEquals("FAILED", failedTelemetry.outcome());
        assertEquals("boom", failedTelemetry.errorSummary());
        assertEquals(new RunTelemetryEvent.StepCounts(0, 1, 1), failedTelemetry.stepCounts());

        RunEvent.RunCancelled cancelEvent = new RunEvent.RunCancelled("run-1", "User cancelled", List.of(partial), T0);
        assertEquals("run_cancelled", cancelEvent.eventType());
        RunState cancelledState = RunStateMachine.step(running, cancelEvent);
        RunState.Cancelled cancelled = assertInstanceOf(RunState.Cancelled.class, cancelledState);
        assertEquals("User cancelled", cancelled.reason());
        assertEquals(List.of(partial), cancelled.artifacts());

        RunTelemetryEvent cancelledTelemetry = RunStateMachine.buildCompletionTelemetry(META, cancelled, 0, 4);
        assertEquals("CANCELLED", cancelledTelemetry.outcome());
        assertEquals(0L, cancelledTelemetry.durationMs());
        assertEquals("User cancelled", cancelledTelemetry.errorSummary());
    }

    @Test
    void illegalTransitionsAreSafelyIgnored() {
        RunState idle = RunState.Idle.INSTANCE;
        assertEquals(idle, RunStateMachine.step(idle, new RunEvent.StepStarted("run-1", 1, "Given", "x", T0)));
        assertEquals(idle, RunStateMachine.step(idle, new RunEvent.LogLine("run-1", "INFO", "l", "m", T0)));
        assertEquals(idle, RunStateMachine.step(idle, new RunEvent.RunFinished("run-1", true, "", List.of(), T0)));
        assertEquals(idle, RunStateMachine.step(idle, new RunEvent.RunCancelled("run-1", "c", List.of(), T0)));

        RunState running = RunStateMachine.step(
                idle, new RunEvent.RunStarted("run-1", "features/loan.feature", "Approve loan", 1, false, TRACE, T0));
        // Duplicate RunStarted ignored
        assertEquals(
                running,
                RunStateMachine.step(
                        running,
                        new RunEvent.RunStarted("run-1", "features/loan.feature", "Approve loan", 1, false, TRACE, T1)));
        // Mismatched runId ignored
        assertEquals(
                running,
                RunStateMachine.step(running, new RunEvent.LogLine("other-run", "INFO", "l", "m", T1)));

        // Terminal states are absorbing
        RunState succeeded = RunStateMachine.step(
                running, new RunEvent.RunFinished("run-1", true, "", List.of(), T1));
        assertEquals(succeeded, RunStateMachine.step(succeeded, new RunEvent.LogLine("run-1", "INFO", "l", "late", T2)));

        RunState failed = RunStateMachine.step(
                running, new RunEvent.RunFinished("run-1", false, "err", List.of(), T1));
        assertEquals(failed, RunStateMachine.step(failed, new RunEvent.RunCancelled("run-1", "late", List.of(), T2)));

        RunState cancelled = RunStateMachine.step(
                running, new RunEvent.RunCancelled("run-1", "stop", List.of(), T1));
        assertEquals(cancelled, RunStateMachine.step(cancelled, new RunEvent.RunFinished("run-1", true, "", List.of(), T2)));
    }

    @Test
    void countStepsAndRejectionTelemetryCoverAllVariants() {
        List<StepRecord> steps = List.of(
                new StepRecord(1, "Given", "a", StepStatus.PASSED, 1, "", ""),
                new StepRecord(2, "When", "b", StepStatus.FAILED, 1, "e", ""),
                new StepRecord(3, "And", "c", StepStatus.UNDEFINED, 0, "", ""),
                new StepRecord(4, "And", "d", StepStatus.AMBIGUOUS, 0, "", ""),
                new StepRecord(5, "And", "e", StepStatus.PENDING, 0, "", ""),
                new StepRecord(6, "Then", "f", StepStatus.SKIPPED, 0, "", ""),
                new StepRecord(7, "And", "g", StepStatus.RUNNING, 0, "", ""));
        assertEquals(new RunTelemetryEvent.StepCounts(1, 4, 1), RunStateMachine.countSteps(steps));

        RunRequest req = RunRequest.exploratory("features/a.feature", 0, 2, Map.of());
        assertEquals(
                "REJECTED_SATURATED",
                RunStateMachine.buildRejectionTelemetry(req, TRACE, new RunRejection.Saturated(4, 4), 4, 4, T0)
                        .outcome());
        assertEquals(
                "REJECTED_INVALID_SLICE",
                RunStateMachine.buildRejectionTelemetry(req, TRACE, new RunRejection.InvalidSlice("bad"), 0, 4, T0)
                        .outcome());
        assertEquals(
                "REJECTED_INVALID_PARAMS",
                RunStateMachine.buildRejectionTelemetry(
                                req, TRACE, new RunRejection.InvalidParameters(Map.of("p", "req")), 0, 4, T0)
                        .outcome());
        assertEquals(
                "REJECTED_NOT_FOUND",
                RunStateMachine.buildRejectionTelemetry(
                                req, TRACE, new RunRejection.ScenarioNotFound("features/a.feature", 9), 0, 4, T0)
                        .outcome());

        assertThrows(
                IllegalArgumentException.class,
                () -> RunStateMachine.buildCompletionTelemetry(META, RunState.Idle.INSTANCE, 0, 4));
        RunState running = RunStateMachine.step(
                RunState.Idle.INSTANCE,
                new RunEvent.RunStarted("run-1", "features/loan.feature", "Approve loan", 1, false, TRACE, T0));
        assertThrows(
                IllegalArgumentException.class,
                () -> RunStateMachine.buildCompletionTelemetry(META, running, 1, 4));
    }

    @Test
    void activeRunsTracksConcurrencyAndCompletion() {
        ActiveRuns runs = ActiveRuns.empty();
        assertEquals(0, runs.activeCount());
        assertFalse(runs.isSaturated(1));

        AtomicBoolean cancelled = new AtomicBoolean(false);
        runs = runs.reserve("r1", () -> cancelled.set(true));
        assertEquals(1, runs.activeCount());
        assertTrue(runs.isSaturated(1));
        assertEquals(Optional.of(RunState.Idle.INSTANCE), runs.stateOf("r1"));
        runs.cancelHandle("r1").orElseThrow().run();
        assertTrue(cancelled.get());

        runs = runs.applyEvent(
                "r1", new RunEvent.RunStarted("r1", "f.feature", "S", 1, false, TRACE, T0));
        assertInstanceOf(RunState.Running.class, runs.stateOf("r1").orElseThrow());

        runs = runs.complete("r1", new RunEvent.RunFinished("r1", true, "", List.of(), T1));
        assertEquals(0, runs.activeCount());
        assertFalse(runs.isSaturated(1));
        assertTrue(runs.cancelHandle("r1").isEmpty());
        assertInstanceOf(RunState.Succeeded.class, runs.stateOf("r1").orElseThrow());
    }

    @Test
    void runPreparationValidatesCatalogSliceAndParameters() {
        String gherkin = """
                Feature: Demo
                  Scenario: First
                    Given step one
                    When step two
                """;
        Catalog catalog = CatalogIndexer.index(List.of(new FeatureText("demo.feature", gherkin)));
        RuntimeConfig config = new RuntimeConfig(
                List.of("glue"),
                List.of(slice -> List.of(RunParameter.string("env").required(true).build())),
                List.of(),
                2);

        // Missing feature
        assertInstanceOf(
                RunRejection.ScenarioNotFound.class,
                ((RunPreparation.Rejected) RunPreparation.prepare(
                                catalog, RunRequest.exploratory("missing.feature", 0, 1, Map.of()), config))
                        .rejection());

        // Scenario index out of bounds
        assertInstanceOf(
                RunRejection.ScenarioNotFound.class,
                ((RunPreparation.Rejected) RunPreparation.prepare(
                                catalog, RunRequest.exploratory("demo.feature", 3, 1, Map.of()), config))
                        .rejection());

        // Invalid slice (stopAtStep < 1)
        assertInstanceOf(
                RunRejection.InvalidSlice.class,
                ((RunPreparation.Rejected) RunPreparation.prepare(
                                catalog,
                                new RunRequest("demo.feature", 0, 0, SliceOverrides.none(), Map.of(), false),
                                config))
                        .rejection());

        // Invalid parameters (missing required env)
        assertInstanceOf(
                RunRejection.InvalidParameters.class,
                ((RunPreparation.Rejected) RunPreparation.prepare(
                                catalog, RunRequest.exploratory("demo.feature", 0, 1, Map.of()), config))
                        .rejection());

        // Valid ready preparation
        RunPreparation ready = RunPreparation.prepare(
                catalog, RunRequest.exploratory("demo.feature", 0, 1, Map.of("env", "staging")), config);
        RunPreparation.Ready ok = assertInstanceOf(RunPreparation.Ready.class, ready);
        assertEquals(1, ok.slice().descriptor().activeSteps().size());
        assertEquals("staging", ok.resolvedParams().get("env"));
    }

    @Test
    void valueTypeGuardsRejectInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> new StepRecord(0, "G", "t", StepStatus.PASSED, 0, "", ""));
        assertThrows(IllegalArgumentException.class, () -> new StepRecord(1, "G", "t", StepStatus.PASSED, -1, "", ""));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RunEvent.RunStarted("r", "f", "s", 0, false, TRACE, T0));
        assertThrows(IllegalArgumentException.class, () -> new RunEvent.StepStarted("r", 0, "G", "t", T0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RunEvent.StepFinished("r", 0, "G", "t", StepStatus.PASSED, 0, "", "", T0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RunEvent.StepFinished("r", 1, "G", "t", StepStatus.PASSED, -1, "", "", T0));
        assertThrows(IllegalArgumentException.class, () -> new RunMetadata("r", TRACE, "f", "s", 0, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RunRequest("f", -1, 1, SliceOverrides.none(), Map.of(), false));
        assertThrows(IllegalArgumentException.class, () -> new RunRejection.Saturated(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> new RunRejection.Saturated(0, 0));
        assertThrows(
                IllegalArgumentException.class, () -> new RuntimeConfig(List.of(), List.of(), List.of(), 0));
        assertEquals(4, RuntimeConfig.of(List.of("glue")).maxConcurrentRuns());
        assertTrue(RunExecutionOutcome.passedOutcome().passed());
        assertFalse(RunExecutionOutcome.failedOutcome("err").passed());
        assertTrue(RunExecutionOutcome.cancelledOutcome("c").cancelled());
        assertEquals("r1", new RunSubmission.Accepted("r1", TRACE).runId());
    }
}
