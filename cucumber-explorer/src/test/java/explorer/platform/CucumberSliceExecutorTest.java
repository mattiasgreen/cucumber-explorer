package explorer.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.api.Artifact;
import explorer.api.RunContext;
import explorer.core.catalog.BuiltSlice;
import explorer.core.catalog.Catalog;
import explorer.core.catalog.CatalogIndexer;
import explorer.core.catalog.FeatureText;
import explorer.core.catalog.SliceSynthesizer;
import explorer.core.run.RunEvent;
import explorer.core.run.RunExecutionOutcome;
import explorer.core.run.StepStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class CucumberSliceExecutorTest {

    private static final String GLUE = "explorer.platform.testglue";
    private static final Instant FIXED_TIME = Instant.parse("2026-01-01T12:00:00Z");

    private static final String FEATURE_TEXT = """
            Feature: Customer Onboarding
              Scenario: Happy onboarding with child virtual thread
                Given a customer "alice" is created
                When a child virtual thread logs for the customer
                Then the customer setup is complete

              Scenario: Failing midway
                Given a customer "bob" is created
                When a step fails midway with "Credit check failed"
                Then the customer setup is complete
            """;

    @Test
    void executesInMemorySliceWithPicoContainerChildVirtualThreadAndTeardownOptOut() {
        BuiltSlice slice = synthesize(0, 3);
        CucumberSliceExecutor executor = new CucumberSliceExecutor(() -> FIXED_TIME);

        // Teardown = false (default exploratory mode)
        List<RunEvent> eventsNoTeardown = new CopyOnWriteArrayList<>();
        RunContext ctxNoTeardown = RunContext.create(
                false,
                Map.of("env", "staging"),
                (lvl, logger, msg) ->
                        eventsNoTeardown.add(new RunEvent.LogLine("run-1", lvl, logger, msg, FIXED_TIME)));

        RunExecutionOutcome outcomeNoTeardown =
                executor.execute("run-1", slice, ctxNoTeardown, List.of(GLUE), eventsNoTeardown::add);

        assertTrue(outcomeNoTeardown.passed());
        assertFalse(outcomeNoTeardown.cancelled());
        assertTrue(ctxNoTeardown.artifacts().contains(new Artifact.Value("Customer ID", "alice-staging")));
        assertTrue(ctxNoTeardown.artifacts().contains(new Artifact.Value("Child Saw", "alice-staging")));
        assertFalse(ctxNoTeardown.artifacts().stream().anyMatch(a -> "Teardown".equals(a.label())));

        List<RunEvent.LogLine> logs = eventsNoTeardown.stream()
                .filter(RunEvent.LogLine.class::isInstance)
                .map(RunEvent.LogLine.class::cast)
                .toList();
        assertTrue(logs.stream().anyMatch(l -> l.message().contains("before-hook:")));
        assertTrue(logs.stream().anyMatch(l -> l.message().equals("bridge-log:alice-staging")));
        assertTrue(logs.stream().anyMatch(l -> l.message().equals("child-log:alice-staging")));
        assertTrue(logs.stream().anyMatch(l -> l.message().equals("teardown-skipped")));

        // Teardown = true
        List<RunEvent> eventsWithTeardown = new CopyOnWriteArrayList<>();
        RunContext ctxWithTeardown = RunContext.create(
                true,
                Map.of("env", "prod"),
                (lvl, logger, msg) ->
                        eventsWithTeardown.add(new RunEvent.LogLine("run-2", lvl, logger, msg, FIXED_TIME)));

        RunExecutionOutcome outcomeWithTeardown =
                executor.execute("run-2", slice, ctxWithTeardown, List.of(GLUE), eventsWithTeardown::add);

        assertTrue(outcomeWithTeardown.passed());
        assertTrue(ctxWithTeardown.artifacts().contains(new Artifact.Value("Teardown", "executed")));
    }

    @Test
    void midRunFailureCapturesStackTracePreservesPartialArtifactsAndSkipsRemainingSteps() {
        BuiltSlice slice = synthesize(1, 3);
        CucumberSliceExecutor executor = new CucumberSliceExecutor(() -> FIXED_TIME);
        List<RunEvent> events = new CopyOnWriteArrayList<>();
        RunContext ctx = RunContext.create(
                false,
                Map.of("env", "qa"),
                (lvl, logger, msg) -> events.add(new RunEvent.LogLine("run-fail", lvl, logger, msg, FIXED_TIME)));

        RunExecutionOutcome outcome = executor.execute("run-fail", slice, ctx, List.of(GLUE), events::add);

        assertFalse(outcome.passed());
        assertFalse(outcome.cancelled());
        assertTrue(outcome.errorMessage().contains("Credit check failed"));

        List<RunEvent.StepFinished> finishedSteps = events.stream()
                .filter(RunEvent.StepFinished.class::isInstance)
                .map(RunEvent.StepFinished.class::cast)
                .toList();
        assertEquals(3, finishedSteps.size());
        assertEquals(StepStatus.PASSED, finishedSteps.get(0).status());
        assertEquals(StepStatus.FAILED, finishedSteps.get(1).status());
        assertTrue(finishedSteps.get(1).errorMessage().contains("Credit check failed"));
        assertTrue(finishedSteps.get(1).stackTrace().contains("AssertionError"));
        assertEquals(StepStatus.SKIPPED, finishedSteps.get(2).status());

        // Partial Handoff Card Artifacts recorded before and inside failing step are preserved!
        List<Artifact> artifacts = ctx.artifacts();
        assertTrue(artifacts.contains(new Artifact.Value("Customer ID", "bob-qa")));
        assertTrue(artifacts.contains(new Artifact.Value("Partial Artifact", "bob-qa")));
    }

    @Test
    void concurrentRunsAreCompletelyIsolatedAcrossVirtualThreads() throws Exception {
        BuiltSlice slice = synthesize(0, 3);
        CucumberSliceExecutor executor = new CucumberSliceExecutor(() -> FIXED_TIME);

        List<RunEvent> eventsA = new CopyOnWriteArrayList<>();
        List<RunEvent> eventsB = new CopyOnWriteArrayList<>();
        RunContext ctxA = RunContext.create(
                false,
                Map.of("env", "envA"),
                (lvl, logger, msg) -> eventsA.add(new RunEvent.LogLine("run-A", lvl, logger, msg, FIXED_TIME)));
        RunContext ctxB = RunContext.create(
                false,
                Map.of("env", "envB"),
                (lvl, logger, msg) -> eventsB.add(new RunEvent.LogLine("run-B", lvl, logger, msg, FIXED_TIME)));

        CountDownLatch startGate = new CountDownLatch(1);
        AtomicReference<RunExecutionOutcome> outA = new AtomicReference<>();
        AtomicReference<RunExecutionOutcome> outB = new AtomicReference<>();

        Thread tA = Thread.ofVirtual().start(() -> {
            await(startGate);
            outA.set(executor.execute("run-A", slice, ctxA, List.of(GLUE), eventsA::add));
        });
        Thread tB = Thread.ofVirtual().start(() -> {
            await(startGate);
            outB.set(executor.execute("run-B", slice, ctxB, List.of(GLUE), eventsB::add));
        });

        startGate.countDown();
        tA.join(10_000);
        tB.join(10_000);

        assertTrue(outA.get().passed());
        assertTrue(outB.get().passed());

        assertTrue(eventsA.stream().noneMatch(e -> e instanceof RunEvent.LogLine l && l.message().contains("envB")));
        assertTrue(eventsB.stream().noneMatch(e -> e instanceof RunEvent.LogLine l && l.message().contains("envA")));
        assertTrue(ctxA.artifacts().stream().noneMatch(a -> a.toString().contains("envB")));
        assertTrue(ctxB.artifacts().stream().noneMatch(a -> a.toString().contains("envA")));
    }

    private static BuiltSlice synthesize(int scenarioIndex, int stopAtStep) {
        Catalog catalog = CatalogIndexer.index(List.of(new FeatureText("onboarding.feature", FEATURE_TEXT)));
        return (BuiltSlice) SliceSynthesizer.synthesize(
                catalog.features().get(0),
                catalog.features().get(0).scenarios().get(scenarioIndex),
                stopAtStep);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
