package explorer.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.api.ExplorerLogBridge;
import explorer.api.RunParameter;
import explorer.api.Secret;
import explorer.core.catalog.FeatureText;
import explorer.core.catalog.SliceOverrides;
import explorer.core.run.BaselineOutcome;
import explorer.core.run.RunEvent;
import explorer.core.run.RunExecutionOutcome;
import explorer.core.run.RunRejection;
import explorer.core.run.RunRequest;
import explorer.core.run.RunState;
import explorer.core.run.RunSubmission;
import explorer.core.run.RuntimeConfig;
import explorer.core.run.StepStatus;
import explorer.core.telemetry.MetricSample;
import explorer.core.telemetry.RunTelemetryEvent;
import explorer.platform.NoOpTelemetry;
import explorer.platform.StructuredStdoutTelemetry;
import explorer.platform.SystemClock;
import explorer.shell.ports.ClockPort;
import explorer.shell.ports.CucumberRunnerPort;
import explorer.shell.ports.FeatureSource;
import explorer.shell.ports.TelemetryPort;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ExplorerRuntimeTest {

    private static final Pattern TRACEPARENT_PATTERN =
            Pattern.compile("^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$");

    private static final String SAMPLE_FEATURE = """
            Feature: Loan Application
              Scenario: Submit loan
                Given a customer exists
                When the customer submits a loan
                Then the loan is pending
            """;

    @Test
    void happyRunStreamsEventsUpdatesStateAndEmitsWideEventAndRedUseMetrics() throws Exception {
        ManualClock clock = new ManualClock(Instant.parse("2026-01-01T10:00:00Z"));
        InMemoryTelemetry telemetry = new InMemoryTelemetry();
        CountDownLatch finished = new CountDownLatch(1);
        List<RunEvent> events = new CopyOnWriteArrayList<>();

        CucumberRunnerPort fakeRunner = (runId, slice, ctx, glue, sink) -> {
            clock.advanceSeconds(1);
            sink.accept(new RunEvent.StepStarted(runId, 1, "Given", "a customer exists", clock.now()));
            ctx.log("creating customer");
            ctx.record("Customer ID", "CUST-42");
            sink.accept(new RunEvent.StepFinished(
                    runId, 1, "Given", "a customer exists", StepStatus.PASSED, 25L, "", "", clock.now()));
            clock.advanceSeconds(2);
            return RunExecutionOutcome.passedOutcome();
        };

        ExplorerRuntime runtime = new ExplorerRuntime(
                new CatalogLoader(inMemoryFeature("features/loan.feature", SAMPLE_FEATURE)),
                fakeRunner,
                clock,
                telemetry,
                RuntimeConfig.of(List.of("demo.glue")));

        RunSubmission submission = runtime.startRun(
                RunRequest.exploratory("features/loan.feature", 0, 1, Map.of()),
                ev -> {
                    events.add(ev);
                    if (ev instanceof RunEvent.RunFinished) {
                        finished.countDown();
                    }
                });

        RunSubmission.Accepted accepted = assertInstanceOf(RunSubmission.Accepted.class, submission);
        assertTrue(TRACEPARENT_PATTERN.matcher(accepted.traceparent()).matches());
        assertTrue(finished.await(5, TimeUnit.SECONDS));

        // Wait briefly for telemetry emission right after RunFinished
        telemetry.awaitWideEvents(1);

        assertEquals(0, runtime.activeRunCount());
        RunState.Succeeded state =
                assertInstanceOf(RunState.Succeeded.class, runtime.stateOf(accepted.runId()).orElseThrow());
        assertEquals(1, state.steps().size());
        assertEquals(1, state.logs().size());
        assertEquals(1, state.artifacts().size());
        assertEquals(new explorer.api.Artifact.Value("Customer ID", "CUST-42"), state.artifacts().get(0));

        assertEquals(
                List.of("run_started", "step_started", "log_line", "step_finished", "run_finished"),
                events.stream().map(RunEvent::eventType).toList());

        RunTelemetryEvent wide = telemetry.wideEvents.get(0);
        assertEquals("SUCCEEDED", wide.outcome());
        assertEquals(accepted.traceparent(), wide.traceparent());
        assertEquals(3000L, wide.durationMs());
        assertEquals(1, wide.artifactCount());
        telemetry.awaitMetrics(3);
        assertEquals(3, telemetry.metrics.size());
    }

    @Test
    void enforcesMaxConcurrentRunsAndRejectsWithSaturated() throws Exception {
        ManualClock clock = new ManualClock(Instant.parse("2026-01-01T10:00:00Z"));
        InMemoryTelemetry telemetry = new InMemoryTelemetry();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);

        CucumberRunnerPort blockingRunner = (runId, slice, ctx, glue, sink) -> {
            entered.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return RunExecutionOutcome.cancelledOutcome("Interrupted");
            }
            return RunExecutionOutcome.passedOutcome();
        };

        ExplorerRuntime runtime = new ExplorerRuntime(
                new CatalogLoader(inMemoryFeature("features/loan.feature", SAMPLE_FEATURE)),
                blockingRunner,
                clock,
                telemetry,
                new RuntimeConfig(List.of("demo.glue"), List.of(), List.of(), 1));

        RunSubmission first = runtime.startRun(
                RunRequest.exploratory("features/loan.feature", 0, 1, Map.of()),
                ev -> {
                    if (ev instanceof RunEvent.RunFinished) {
                        done.countDown();
                    }
                });
        assertInstanceOf(RunSubmission.Accepted.class, first);
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertEquals(1, runtime.activeRunCount());

        RunSubmission second = runtime.startRun(
                RunRequest.exploratory("features/loan.feature", 0, 1, Map.of()), ev -> {});
        RunSubmission.Rejected rejected = assertInstanceOf(RunSubmission.Rejected.class, second);
        RunRejection.Saturated saturated = assertInstanceOf(RunRejection.Saturated.class, rejected.rejection());
        assertEquals(1, saturated.activeRuns());
        assertEquals(1, saturated.maxConcurrentRuns());

        assertTrue(telemetry.wideEvents.stream().anyMatch(e -> "REJECTED_SATURATED".equals(e.outcome())));

        release.countDown();
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(0, runtime.activeRunCount());
    }

    @Test
    void cancelInterruptsWorkerVirtualThreadAndEmitsCancelledEventAndTelemetry() throws Exception {
        ManualClock clock = new ManualClock(Instant.parse("2026-01-01T10:00:00Z"));
        InMemoryTelemetry telemetry = new InMemoryTelemetry();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch cancelledEventSeen = new CountDownLatch(1);
        AtomicReference<RunEvent> terminalRef = new AtomicReference<>();

        CucumberRunnerPort blockingRunner = (runId, slice, ctx, glue, sink) -> {
            ctx.record("Partial", "kept");
            entered.countDown();
            try {
                Thread.sleep(30_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return RunExecutionOutcome.cancelledOutcome("Interrupted by user");
            }
            return RunExecutionOutcome.passedOutcome();
        };

        ExplorerRuntime runtime = new ExplorerRuntime(
                new CatalogLoader(inMemoryFeature("features/loan.feature", SAMPLE_FEATURE)),
                blockingRunner,
                clock,
                telemetry,
                RuntimeConfig.of(List.of("demo.glue")));

        RunSubmission.Accepted accepted = (RunSubmission.Accepted) runtime.startRun(
                RunRequest.exploratory("features/loan.feature", 0, 2, Map.of()),
                ev -> {
                    if (ev instanceof RunEvent.RunCancelled) {
                        terminalRef.set(ev);
                        cancelledEventSeen.countDown();
                    }
                });

        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertTrue(runtime.cancel(accepted.runId()));
        assertTrue(cancelledEventSeen.await(5, TimeUnit.SECONDS));
        telemetry.awaitWideEvents(1);

        RunEvent.RunCancelled cancelled = assertInstanceOf(RunEvent.RunCancelled.class, terminalRef.get());
        assertEquals(1, cancelled.artifacts().size());
        assertInstanceOf(RunState.Cancelled.class, runtime.stateOf(accepted.runId()).orElseThrow());
        assertEquals("CANCELLED", telemetry.wideEvents.get(0).outcome());
        assertFalse(runtime.cancel("non-existent-run"));
    }

    @Test
    void parameterValidationFailureRejectsWithoutInvokingRunner() {
        ManualClock clock = new ManualClock(Instant.parse("2026-01-01T10:00:00Z"));
        InMemoryTelemetry telemetry = new InMemoryTelemetry();
        CucumberRunnerPort failIfCalled = (runId, slice, ctx, glue, sink) -> {
            throw new AssertionError("Runner should not be invoked when validation fails");
        };

        RuntimeConfig config = new RuntimeConfig(
                List.of("demo.glue"),
                List.of(slice -> List.of(RunParameter.string("env").required(true).build())),
                List.of(),
                4);

        ExplorerRuntime runtime = new ExplorerRuntime(
                new CatalogLoader(inMemoryFeature("features/loan.feature", SAMPLE_FEATURE)),
                failIfCalled,
                clock,
                telemetry,
                config);

        RunSubmission submission = runtime.startRun(
                RunRequest.exploratory("features/loan.feature", 0, 1, Map.of()), ev -> {});
        RunSubmission.Rejected rejected = assertInstanceOf(RunSubmission.Rejected.class, submission);
        RunRejection.InvalidParameters invalid =
                assertInstanceOf(RunRejection.InvalidParameters.class, rejected.rejection());
        assertTrue(invalid.fieldErrors().containsKey("env"));
        assertEquals("REJECTED_INVALID_PARAMS", telemetry.wideEvents.get(0).outcome());
    }

    @Test
    void structuredStdoutTelemetryAndSystemClockAndNoOpTelemetryWorkCleanly() {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        StructuredStdoutTelemetry stdoutTelemetry =
                new StructuredStdoutTelemetry(new PrintStream(baos, true, StandardCharsets.UTF_8));
        Instant now = new SystemClock().now();
        RunTelemetryEvent event = new RunTelemetryEvent(
                "r1",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                "f.feature",
                "Quoted \"name\"",
                1,
                false,
                "SUCCEEDED",
                15L,
                new RunTelemetryEvent.StepCounts(1, 0, 0),
                0,
                0,
                4,
                "line1\nline2",
                now);
        stdoutTelemetry.emitWideEvent(event);
        for (MetricSample sample : event.toRedUseMetrics()) {
            stdoutTelemetry.recordMetric(sample);
        }
        String output = baos.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("\"type\":\"wide_event\""));
        assertTrue(output.contains("Quoted \\\"name\\\""));
        assertTrue(output.contains("\"type\":\"metric\""));

        NoOpTelemetry noOp = new NoOpTelemetry();
        noOp.emitWideEvent(event);
        noOp.recordMetric(event.toRedUseMetrics().get(0));
    }

    @Test
    void runBaselineReturnsEmptyWhenUnconfiguredAndExecutesWithSecretsArtifactsAndLogsWhenConfigured() {
        ManualClock clock = new ManualClock(Instant.parse("2026-01-01T10:00:00Z"));
        CatalogLoader loader = new CatalogLoader(inMemoryFeature("features/loan.feature", SAMPLE_FEATURE));
        CucumberRunnerPort noopRunner = (runId, slice, ctx, glue, sink) -> RunExecutionOutcome.passedOutcome();

        ExplorerRuntime unconfigured = new ExplorerRuntime(
                loader, noopRunner, clock, new NoOpTelemetry(), RuntimeConfig.of(List.of("demo.glue")));
        assertTrue(unconfigured.runBaseline(Map.of("customerId", "CUST-1")).isEmpty());

        RuntimeConfig configured = new RuntimeConfig(
                List.of("demo.glue"),
                List.of(RunParameter.secret("apiToken").global()),
                List.of(),
                4,
                java.util.Optional.of(ctx -> {
                    assertFalse(ctx.isTeardownEnabled());
                    String cust = ctx.stringParam("customerId", "");
                    String token = ctx.secretParam("apiToken").map(Secret::reveal).orElse("");
                    ctx.log("Direct log for " + cust);
                    ExplorerLogBridge.emit("INFO", "baseline.bridge", "Bridge log tokenLen=" + token.length());
                    ctx.record("Baseline Summary", "Converged data for " + cust);
                }));
        ExplorerRuntime runtime = new ExplorerRuntime(loader, noopRunner, clock, new NoOpTelemetry(), configured);

        BaselineOutcome ok = runtime.runBaseline(Map.of("customerId", "CUST-42", "apiToken", "tok-secret"))
                .orElseThrow();
        assertTrue(ok.succeeded());
        assertEquals("SUCCEEDED", ok.status());
        assertEquals("", ok.error());
        assertEquals(1, ok.artifacts().size());
        assertEquals(2, ok.logs().size());
        assertTrue(ok.logs().get(0).message().contains("CUST-42"));
        assertTrue(ok.logs().get(1).message().contains("tokenLen=10"));

        RuntimeConfig failing = new RuntimeConfig(
                List.of("demo.glue"),
                List.of(),
                List.of(),
                4,
                java.util.Optional.of(ctx -> {
                    ctx.log("About to fail");
                    throw new IllegalStateException("Portal 503");
                }));
        ExplorerRuntime failingRuntime = new ExplorerRuntime(loader, noopRunner, clock, new NoOpTelemetry(), failing);
        BaselineOutcome failed = failingRuntime.runBaseline(Map.of()).orElseThrow();
        assertFalse(failed.succeeded());
        assertEquals("FAILED", failed.status());
        assertEquals("Portal 503", failed.error());
        assertEquals(1, failed.logs().size());
    }

    @Test
    void resetToBaselineBeforeRunConvergesBeforeCucumberStreamsLogsAndAbortsOnFailure() throws Exception {
        ManualClock clock = new ManualClock(Instant.parse("2026-01-01T10:00:00Z"));
        CatalogLoader loader = new CatalogLoader(inMemoryFeature("features/loan.feature", SAMPLE_FEATURE));
        List<String> order = new CopyOnWriteArrayList<>();

        RuntimeConfig okConfig = new RuntimeConfig(
                List.of("demo.glue"),
                List.of(RunParameter.string("customerId").global()),
                List.of(),
                4,
                java.util.Optional.of(ctx -> {
                    order.add("baseline:" + ctx.stringParam("customerId", ""));
                    ctx.log("Converging baseline for " + ctx.stringParam("customerId", ""));
                }));
        CucumberRunnerPort trackingRunner = (runId, slice, ctx, glue, sink) -> {
            order.add("cucumber");
            return RunExecutionOutcome.passedOutcome();
        };
        ExplorerRuntime runtime = new ExplorerRuntime(loader, trackingRunner, clock, new NoOpTelemetry(), okConfig);

        // 1. Default resetToBaselineBeforeRun=false skips baseline convergence
        CountDownLatch skippedDone = new CountDownLatch(1);
        runtime.startRun(
                RunRequest.exploratory("features/loan.feature", 0, 1, Map.of("customerId", "CUST-1")),
                ev -> {
                    if (ev instanceof RunEvent.RunFinished) {
                        skippedDone.countDown();
                    }
                });
        assertTrue(skippedDone.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("cucumber"), order);
        order.clear();

        // 2. resetToBaselineBeforeRun=true runs baseline before Cucumber and streams log_line events
        CountDownLatch withBaselineDone = new CountDownLatch(1);
        List<RunEvent> okEvents = new CopyOnWriteArrayList<>();
        runtime.startRun(
                new RunRequest(
                        "features/loan.feature",
                        0,
                        1,
                        SliceOverrides.none(),
                        Map.of("customerId", "CUST-2"),
                        false,
                        true),
                ev -> {
                    okEvents.add(ev);
                    if (ev instanceof RunEvent.RunFinished) {
                        withBaselineDone.countDown();
                    }
                });
        assertTrue(withBaselineDone.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("baseline:CUST-2", "cucumber"), order);
        assertTrue(okEvents.stream()
                .anyMatch(e -> e instanceof RunEvent.LogLine ll && ll.message().contains("Converging baseline for CUST-2")));

        // 3. When baseline throws, run aborts cleanly as FAILED without invoking Cucumber
        CucumberRunnerPort failIfCalled = (runId, slice, ctx, glue, sink) -> {
            throw new AssertionError("Cucumber runner must not execute when baseline convergence fails");
        };
        RuntimeConfig failingConfig = new RuntimeConfig(
                List.of("demo.glue"),
                List.of(),
                List.of(),
                4,
                java.util.Optional.of(ctx -> {
                    ctx.log("Starting baseline reset");
                    throw new IllegalStateException("Baseline backend down");
                }));
        ExplorerRuntime failingRuntime =
                new ExplorerRuntime(loader, failIfCalled, clock, new NoOpTelemetry(), failingConfig);
        CountDownLatch failDone = new CountDownLatch(1);
        AtomicReference<RunEvent.RunFinished> failTerminal = new AtomicReference<>();
        failingRuntime.startRun(
                new RunRequest("features/loan.feature", 0, 1, SliceOverrides.none(), Map.of(), false, true),
                ev -> {
                    if (ev instanceof RunEvent.RunFinished rf) {
                        failTerminal.set(rf);
                        failDone.countDown();
                    }
                });
        assertTrue(failDone.await(5, TimeUnit.SECONDS));
        assertFalse(failTerminal.get().passed());
        assertTrue(failTerminal.get().errorMessage().contains("Baseline backend down"));
    }

    private static FeatureSource inMemoryFeature(String uri, String gherkin) {
        return () -> List.of(new FeatureText(uri, gherkin));
    }

    private static final class ManualClock implements ClockPort {
        private final AtomicReference<Instant> current;

        ManualClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceSeconds(long seconds) {
            current.updateAndGet(t -> t.plusSeconds(seconds));
        }

        @Override
        public Instant now() {
            return current.get();
        }
    }

    private static final class InMemoryTelemetry implements TelemetryPort {
        final List<RunTelemetryEvent> wideEvents = new CopyOnWriteArrayList<>();
        final List<MetricSample> metrics = new CopyOnWriteArrayList<>();
        private final CountDownLatch firstWide = new CountDownLatch(1);

        @Override
        public void emitWideEvent(RunTelemetryEvent event) {
            wideEvents.add(event);
            firstWide.countDown();
        }

        @Override
        public void recordMetric(MetricSample sample) {
            metrics.add(sample);
        }

        void awaitWideEvents(int expected) throws InterruptedException {
            assertTrue(firstWide.await(5, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (wideEvents.size() < expected && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertTrue(wideEvents.size() >= expected);
        }

        void awaitMetrics(int expected) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (metrics.size() < expected && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertTrue(metrics.size() >= expected);
        }
    }
}
