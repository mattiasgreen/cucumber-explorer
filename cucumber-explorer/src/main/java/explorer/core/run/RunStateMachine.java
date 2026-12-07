package explorer.core.run;

import explorer.core.telemetry.RunTelemetryEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure, total Functional Core state machine for Run lifecycle transitions
 * and Wide Structured Event derivation.
 */
public final class RunStateMachine {

    private RunStateMachine() {}

    public static RunState step(RunState state, RunEvent event) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(event, "event");

        return switch (state) {
            case RunState.Idle ignored -> stepFromIdle(state, event);
            case RunState.Running running -> stepFromRunning(running, event);
            case RunState.Succeeded ignored -> state;
            case RunState.Failed ignored -> state;
            case RunState.Cancelled ignored -> state;
        };
    }

    public static RunTelemetryEvent.StepCounts countSteps(List<StepRecord> steps) {
        Objects.requireNonNull(steps, "steps");
        int passed = 0;
        int failed = 0;
        int skipped = 0;
        for (StepRecord step : steps) {
            switch (step.status()) {
                case PASSED -> passed++;
                case FAILED, UNDEFINED, AMBIGUOUS, PENDING -> failed++;
                case SKIPPED -> skipped++;
                case RUNNING -> {
                    // In-flight step is not yet counted in terminal tallies.
                }
            }
        }
        return new RunTelemetryEvent.StepCounts(passed, failed, skipped);
    }

    public static RunTelemetryEvent buildCompletionTelemetry(
            RunMetadata metadata, RunState terminalState, int activeRunsAfter, int maxConcurrentRuns) {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(terminalState, "terminalState");

        return switch (terminalState) {
            case RunState.Succeeded s -> new RunTelemetryEvent(
                    metadata.runId(),
                    metadata.traceparent(),
                    metadata.featureUri(),
                    metadata.scenarioName(),
                    metadata.stopAtStep(),
                    metadata.teardownEnabled(),
                    "SUCCEEDED",
                    durationMs(s.startedAt(), s.finishedAt()),
                    countSteps(s.steps()),
                    s.artifacts().size(),
                    activeRunsAfter,
                    maxConcurrentRuns,
                    "",
                    s.finishedAt());
            case RunState.Failed f -> new RunTelemetryEvent(
                    metadata.runId(),
                    metadata.traceparent(),
                    metadata.featureUri(),
                    metadata.scenarioName(),
                    metadata.stopAtStep(),
                    metadata.teardownEnabled(),
                    "FAILED",
                    durationMs(f.startedAt(), f.finishedAt()),
                    countSteps(f.steps()),
                    f.artifacts().size(),
                    activeRunsAfter,
                    maxConcurrentRuns,
                    f.errorMessage(),
                    f.finishedAt());
            case RunState.Cancelled c -> new RunTelemetryEvent(
                    metadata.runId(),
                    metadata.traceparent(),
                    metadata.featureUri(),
                    metadata.scenarioName(),
                    metadata.stopAtStep(),
                    metadata.teardownEnabled(),
                    "CANCELLED",
                    durationMs(c.startedAt(), c.finishedAt()),
                    countSteps(c.steps()),
                    c.artifacts().size(),
                    activeRunsAfter,
                    maxConcurrentRuns,
                    c.reason(),
                    c.finishedAt());
            case RunState.Idle ignored ->
                throw new IllegalArgumentException("Cannot build completion telemetry for Idle");
            case RunState.Running ignored ->
                throw new IllegalArgumentException("Cannot build completion telemetry for Running");
        };
    }

    public static RunTelemetryEvent buildRejectionTelemetry(
            RunRequest request,
            String traceparent,
            RunRejection rejection,
            int activeRuns,
            int maxConcurrentRuns,
            Instant timestamp) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(traceparent, "traceparent");
        Objects.requireNonNull(rejection, "rejection");
        Objects.requireNonNull(timestamp, "timestamp");

        String outcome = switch (rejection) {
            case RunRejection.Saturated ignored -> "REJECTED_SATURATED";
            case RunRejection.InvalidSlice ignored -> "REJECTED_INVALID_SLICE";
            case RunRejection.InvalidParameters ignored -> "REJECTED_INVALID_PARAMS";
            case RunRejection.ScenarioNotFound ignored -> "REJECTED_NOT_FOUND";
        };
        String summary = switch (rejection) {
            case RunRejection.Saturated s ->
                "Concurrency limit reached (" + s.activeRuns() + "/" + s.maxConcurrentRuns() + ")";
            case RunRejection.InvalidSlice s -> s.reason();
            case RunRejection.InvalidParameters p ->
                "Parameter validation failed for " + p.fieldErrors().size() + " field(s)";
            case RunRejection.ScenarioNotFound n ->
                "Scenario not found: " + n.featureUri() + "#" + n.scenarioIndex();
        };

        return new RunTelemetryEvent(
                "rejected",
                traceparent,
                request.featureUri(),
                "",
                request.stopAtStep(),
                request.teardownEnabled(),
                outcome,
                0L,
                RunTelemetryEvent.StepCounts.ZERO,
                0,
                activeRuns,
                maxConcurrentRuns,
                summary,
                timestamp);
    }

    private static RunState stepFromIdle(RunState idle, RunEvent event) {
        if (event instanceof RunEvent.RunStarted started) {
            return new RunState.Running(started.runId(), started.timestamp(), List.of(), List.of());
        }
        return idle;
    }

    private static RunState stepFromRunning(RunState.Running running, RunEvent event) {
        if (!running.runId().equals(event.runId())) {
            return running;
        }
        return switch (event) {
            case RunEvent.RunStarted ignored -> running;
            case RunEvent.StepStarted started -> new RunState.Running(
                    running.runId(),
                    running.startedAt(),
                    upsertStep(
                            running.steps(),
                            new StepRecord(
                                    started.index(),
                                    started.keyword(),
                                    started.text(),
                                    StepStatus.RUNNING,
                                    0L,
                                    "",
                                    "")),
                    running.logs());
            case RunEvent.StepFinished finished -> new RunState.Running(
                    running.runId(),
                    running.startedAt(),
                    upsertStep(
                            running.steps(),
                            new StepRecord(
                                    finished.index(),
                                    finished.keyword(),
                                    finished.text(),
                                    finished.status(),
                                    finished.durationMs(),
                                    finished.errorMessage(),
                                    finished.stackTrace())),
                    running.logs());
            case RunEvent.LogLine line -> new RunState.Running(
                    running.runId(), running.startedAt(), running.steps(), appendLog(running.logs(), line));
            case RunEvent.RunFinished finished -> finishRunning(running, finished);
            case RunEvent.RunCancelled cancelled -> new RunState.Cancelled(
                    running.runId(),
                    running.startedAt(),
                    cancelled.timestamp(),
                    running.steps(),
                    running.logs(),
                    cancelled.artifacts(),
                    cancelled.reason());
        };
    }

    private static RunState finishRunning(RunState.Running running, RunEvent.RunFinished finished) {
        if (finished.passed()) {
            return new RunState.Succeeded(
                    running.runId(),
                    running.startedAt(),
                    finished.timestamp(),
                    running.steps(),
                    running.logs(),
                    finished.artifacts());
        }
        return new RunState.Failed(
                running.runId(),
                running.startedAt(),
                finished.timestamp(),
                running.steps(),
                running.logs(),
                finished.artifacts(),
                finished.errorMessage());
    }

    private static List<StepRecord> upsertStep(List<StepRecord> existing, StepRecord updated) {
        List<StepRecord> next = new ArrayList<>(existing.size() + 1);
        boolean replaced = false;
        for (StepRecord item : existing) {
            if (item.index() == updated.index()) {
                next.add(updated);
                replaced = true;
            } else {
                next.add(item);
            }
        }
        if (!replaced) {
            next.add(updated);
        }
        return List.copyOf(next);
    }

    private static List<RunEvent.LogLine> appendLog(List<RunEvent.LogLine> existing, RunEvent.LogLine line) {
        List<RunEvent.LogLine> next = new ArrayList<>(existing.size() + 1);
        next.addAll(existing);
        next.add(line);
        return List.copyOf(next);
    }

    private static long durationMs(Instant startedAt, Instant finishedAt) {
        long ms = Duration.between(startedAt, finishedAt).toMillis();
        return Math.max(0L, ms);
    }
}
