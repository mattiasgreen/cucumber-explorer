package explorer.shell;

import explorer.api.BaselineCallback;
import explorer.api.ExplorerContext;
import explorer.api.RunContext;
import explorer.core.catalog.BuiltSlice;
import explorer.core.run.ActiveRuns;
import explorer.core.run.BaselineOutcome;
import explorer.core.run.RunEvent;
import explorer.core.run.RunExecutionOutcome;
import explorer.core.run.RunMetadata;
import explorer.core.run.RunPreparation;
import explorer.core.run.RunRejection;
import explorer.core.run.RunRequest;
import explorer.core.run.RunState;
import explorer.core.run.RunStateMachine;
import explorer.core.run.RunSubmission;
import explorer.core.run.RuntimeConfig;
import explorer.core.telemetry.MetricSample;
import explorer.core.telemetry.RunTelemetryEvent;
import explorer.core.telemetry.TraceContext;
import explorer.shell.ports.ClockPort;
import explorer.shell.ports.CucumberRunnerPort;
import explorer.shell.ports.TelemetryPort;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Humble Imperative Shell coordinator for exploratory Runs.
 * Enforces {@code maxConcurrentRuns}, validates Slices and Run Parameters upfront,
 * drives the pure {@link RunStateMachine}, supports clean cancellation, and emits
 * Wide Structured Events + RED/USE metrics via {@link TelemetryPort}.
 */
public final class ExplorerRuntime {

    private final CatalogLoader catalogLoader;
    private final CucumberRunnerPort cucumberRunner;
    private final ClockPort clock;
    private final TelemetryPort telemetry;
    private final RuntimeConfig config;
    private final AtomicReference<ActiveRuns> activeRuns;

    public ExplorerRuntime(
            CatalogLoader catalogLoader,
            CucumberRunnerPort cucumberRunner,
            ClockPort clock,
            TelemetryPort telemetry,
            RuntimeConfig config) {
        this.catalogLoader = Objects.requireNonNull(catalogLoader, "catalogLoader");
        this.cucumberRunner = Objects.requireNonNull(cucumberRunner, "cucumberRunner");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry");
        this.config = Objects.requireNonNull(config, "config");
        this.activeRuns = new AtomicReference<>(ActiveRuns.empty());
    }

    public RunSubmission startRun(RunRequest request, Consumer<RunEvent> eventSink) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(eventSink, "eventSink");

        TraceContext trace = newTraceContext();
        RunPreparation prepared = RunPreparation.prepare(catalogLoader.loadCatalog(), request, config);
        if (prepared instanceof RunPreparation.Rejected rejected) {
            return rejectRun(request, trace, rejected.rejection());
        }
        RunPreparation.Ready ready = (RunPreparation.Ready) prepared;

        String runId = UUID.randomUUID().toString();
        CancelLatch latch = new CancelLatch();
        Optional<RunRejection> saturation = tryReserveSlot(runId, latch::cancel);
        if (saturation.isPresent()) {
            return rejectRun(request, trace, saturation.get());
        }

        launchWorker(runId, trace, request, ready, latch, eventSink);
        return new RunSubmission.Accepted(runId, trace.toTraceparent());
    }

    public boolean cancel(String runId) {
        Objects.requireNonNull(runId, "runId");
        Optional<Runnable> handle = currentRuns().cancelHandle(runId);
        if (handle.isEmpty()) {
            return false;
        }
        handle.get().run();
        return true;
    }

    public Optional<RunState> stateOf(String runId) {
        Objects.requireNonNull(runId, "runId");
        return currentRuns().stateOf(runId);
    }

    public int activeRunCount() {
        return currentRuns().activeCount();
    }

    public Optional<BaselineOutcome> runBaseline(Map<String, Object> submittedParams) {
        Objects.requireNonNull(submittedParams, "submittedParams");
        Optional<BaselineCallback> callbackOpt = config.baselineCallback();
        if (callbackOpt.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> prepared = RunPreparation.prepareBaselineParameters(
                catalogLoader.loadCatalog(), config, submittedParams);
        return Optional.of(invokeBaseline(callbackOpt.get(), prepared));
    }

    private BaselineOutcome invokeBaseline(BaselineCallback callback, Map<String, Object> prepared) {
        List<RunEvent.LogLine> logs = Collections.synchronizedList(new ArrayList<>());
        RunContext ctx = RunContext.create(
                false,
                prepared,
                (level, logger, msg) -> logs.add(new RunEvent.LogLine("baseline", level, logger, msg, clock.now())));
        boolean succeeded = true;
        String error = "";
        try {
            ExplorerContext.runWith(ctx, () -> callback.resetToBaseline(ctx));
        } catch (RuntimeException ex) {
            succeeded = false;
            error = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        }
        return new BaselineOutcome(succeeded, ctx.artifacts(), List.copyOf(logs), error);
    }

    private ActiveRuns currentRuns() {
        return Objects.requireNonNull(activeRuns.get(), "activeRuns");
    }

    private Optional<RunRejection> tryReserveSlot(String runId, Runnable cancelHandle) {
        while (true) {
            ActiveRuns current = currentRuns();
            if (current.isSaturated(config.maxConcurrentRuns())) {
                return Optional.of(new RunRejection.Saturated(current.activeCount(), config.maxConcurrentRuns()));
            }
            ActiveRuns next = current.reserve(runId, cancelHandle);
            if (activeRuns.compareAndSet(current, next)) {
                return Optional.empty();
            }
        }
    }

    private void launchWorker(
            String runId,
            TraceContext trace,
            RunRequest request,
            RunPreparation.Ready ready,
            CancelLatch latch,
            Consumer<RunEvent> eventSink) {
        BuiltSlice slice = ready.slice();
        RunMetadata metadata = new RunMetadata(
                runId,
                trace.toTraceparent(),
                slice.descriptor().featureUri(),
                slice.descriptor().scenarioName(),
                slice.descriptor().activeSteps().size(),
                request.teardownEnabled());
        Thread.ofVirtual()
                .name("explorer-run-" + runId)
                .start(() -> executeRun(metadata, ready, request.resetToBaselineBeforeRun(), latch, eventSink));
    }

    private void executeRun(
            RunMetadata metadata,
            RunPreparation.Ready ready,
            boolean resetToBaselineBeforeRun,
            CancelLatch latch,
            Consumer<RunEvent> downstreamSink) {
        latch.attachCurrentThread();
        Object sinkLock = new Object();
        Consumer<RunEvent> orderedSink = event -> dispatchEvent(metadata.runId(), event, sinkLock, downstreamSink);
        RunContext runContext =
                createRunContext(metadata.runId(), metadata.teardownEnabled(), ready.resolvedParams(), orderedSink);

        orderedSink.accept(metadata.toStartedEvent(clock.now()));

        RunExecutionOutcome outcome = executeWithOptionalBaseline(
                metadata.runId(), ready, resetToBaselineBeforeRun, runContext, latch, orderedSink);
        RunEvent terminal = buildTerminalEvent(metadata.runId(), outcome, latch, runContext);
        ActiveRuns after = completeRun(metadata.runId(), terminal, sinkLock, downstreamSink);
        emitCompletionTelemetry(metadata, after);
    }

    private RunContext createRunContext(
            String runId,
            boolean teardownEnabled,
            Map<String, Object> resolvedParams,
            Consumer<RunEvent> orderedSink) {
        return RunContext.create(
                teardownEnabled,
                resolvedParams,
                (level, logger, msg) ->
                        orderedSink.accept(new RunEvent.LogLine(runId, level, logger, msg, clock.now())));
    }

    private RunExecutionOutcome executeWithOptionalBaseline(
            String runId,
            RunPreparation.Ready ready,
            boolean resetToBaselineBeforeRun,
            RunContext runContext,
            CancelLatch latch,
            Consumer<RunEvent> orderedSink) {
        if (resetToBaselineBeforeRun && config.baselineCallback().isPresent()) {
            Optional<RunExecutionOutcome> baselineFailure = convergeBaselineBeforeRun(
                    runId, config.baselineCallback().get(), ready.resolvedParams(), latch, orderedSink);
            if (baselineFailure.isPresent()) {
                return baselineFailure.get();
            }
        }
        return invokeRunner(runId, ready.slice(), runContext, latch, orderedSink);
    }

    private Optional<RunExecutionOutcome> convergeBaselineBeforeRun(
            String runId,
            BaselineCallback callback,
            Map<String, Object> resolvedParams,
            CancelLatch latch,
            Consumer<RunEvent> orderedSink) {
        if (latch.isCancelled()) {
            return Optional.of(RunExecutionOutcome.cancelledOutcome("Cancelled before baseline reset"));
        }
        RunContext baselineCtx = createRunContext(runId, false, resolvedParams, orderedSink);
        try {
            ExplorerContext.runWith(baselineCtx, () -> callback.resetToBaseline(baselineCtx));
            return Optional.empty();
        } catch (RuntimeException ex) {
            if (latch.isCancelled() || Thread.currentThread().isInterrupted()) {
                return Optional.of(RunExecutionOutcome.cancelledOutcome("Run cancelled during baseline reset"));
            }
            String message = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            return Optional.of(RunExecutionOutcome.failedOutcome("Baseline reset failed: " + message));
        }
    }

    private RunExecutionOutcome invokeRunner(
            String runId,
            BuiltSlice slice,
            RunContext runContext,
            CancelLatch latch,
            Consumer<RunEvent> orderedSink) {
        if (latch.isCancelled()) {
            return RunExecutionOutcome.cancelledOutcome("Cancelled before execution");
        }
        try {
            return cucumberRunner.execute(runId, slice, runContext, config.gluePaths(), orderedSink);
        } catch (RuntimeException ex) {
            if (latch.isCancelled() || Thread.currentThread().isInterrupted()) {
                return RunExecutionOutcome.cancelledOutcome("Run cancelled");
            }
            String message = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            return RunExecutionOutcome.failedOutcome(message);
        }
    }

    private RunEvent buildTerminalEvent(
            String runId, RunExecutionOutcome outcome, CancelLatch latch, RunContext runContext) {
        if (outcome.cancelled() || latch.isCancelled()) {
            String reason = outcome.errorMessage().isEmpty() ? "Run cancelled" : outcome.errorMessage();
            return new RunEvent.RunCancelled(runId, reason, runContext.artifacts(), clock.now());
        }
        return new RunEvent.RunFinished(
                runId, outcome.passed(), outcome.errorMessage(), runContext.artifacts(), clock.now());
    }

    private void dispatchEvent(String runId, RunEvent event, Object sinkLock, Consumer<RunEvent> downstreamSink) {
        synchronized (sinkLock) {
            activeRuns.updateAndGet(current -> current.applyEvent(runId, event));
            downstreamSink.accept(event);
        }
    }

    private ActiveRuns completeRun(
            String runId, RunEvent terminalEvent, Object sinkLock, Consumer<RunEvent> downstreamSink) {
        synchronized (sinkLock) {
            ActiveRuns after = activeRuns.updateAndGet(current -> current.complete(runId, terminalEvent));
            downstreamSink.accept(terminalEvent);
            return after;
        }
    }

    private void emitCompletionTelemetry(RunMetadata metadata, ActiveRuns after) {
        RunState terminalState = after.stateOf(metadata.runId()).orElse(RunState.Idle.INSTANCE);
        RunTelemetryEvent wide = RunStateMachine.buildCompletionTelemetry(
                metadata, terminalState, after.activeCount(), config.maxConcurrentRuns());
        emitTelemetry(wide);
    }

    private RunSubmission rejectRun(RunRequest request, TraceContext trace, RunRejection rejection) {
        RunTelemetryEvent wide = RunStateMachine.buildRejectionTelemetry(
                request,
                trace.toTraceparent(),
                rejection,
                currentRuns().activeCount(),
                config.maxConcurrentRuns(),
                clock.now());
        emitTelemetry(wide);
        return new RunSubmission.Rejected(rejection);
    }

    private void emitTelemetry(RunTelemetryEvent wide) {
        telemetry.emitWideEvent(wide);
        for (MetricSample sample : wide.toRedUseMetrics()) {
            telemetry.recordMetric(sample);
        }
    }

    private static TraceContext newTraceContext() {
        return TraceContext.fromUuids(UUID.randomUUID().toString(), UUID.randomUUID().toString());
    }

    private static final class CancelLatch {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicReference<Thread> workerThread = new AtomicReference<>();

        void attachCurrentThread() {
            workerThread.set(Thread.currentThread());
            if (cancelled.get()) {
                Thread.currentThread().interrupt();
            }
        }

        void cancel() {
            cancelled.set(true);
            Thread thread = workerThread.get();
            if (thread != null) {
                thread.interrupt();
            }
        }

        boolean isCancelled() {
            return cancelled.get();
        }
    }
}
