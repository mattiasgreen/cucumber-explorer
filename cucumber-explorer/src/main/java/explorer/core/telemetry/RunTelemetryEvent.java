package explorer.core.telemetry;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Wide Structured Event emitted once per completed or rejected Run.
 * All text fields are CRLF-sanitized and contain zero raw secret values.
 */
public record RunTelemetryEvent(
        String runId,
        String traceparent,
        String featureUri,
        String scenarioName,
        int stopAtStep,
        boolean teardownEnabled,
        String outcome,
        long durationMs,
        StepCounts stepCounts,
        int artifactCount,
        int activeRuns,
        int maxConcurrentRuns,
        String errorSummary,
        Instant timestamp) {

    public record StepCounts(int passed, int failed, int skipped) {
        public static final StepCounts ZERO = new StepCounts(0, 0, 0);

        public StepCounts {
            if (passed < 0 || failed < 0 || skipped < 0) {
                throw new IllegalArgumentException("Step counts must be non-negative");
            }
        }
    }

    public RunTelemetryEvent {
        runId = TelemetrySanitizer.sanitize(Objects.requireNonNull(runId, "runId"));
        traceparent = TelemetrySanitizer.sanitize(Objects.requireNonNull(traceparent, "traceparent"));
        featureUri = TelemetrySanitizer.sanitize(Objects.requireNonNull(featureUri, "featureUri"));
        scenarioName = TelemetrySanitizer.sanitize(Objects.requireNonNull(scenarioName, "scenarioName"));
        outcome = TelemetrySanitizer.sanitize(Objects.requireNonNull(outcome, "outcome"));
        Objects.requireNonNull(stepCounts, "stepCounts");
        errorSummary = TelemetrySanitizer.sanitize(Objects.requireNonNull(errorSummary, "errorSummary"));
        Objects.requireNonNull(timestamp, "timestamp");
        if (durationMs < 0) {
            throw new IllegalArgumentException("durationMs must be >= 0");
        }
        if (artifactCount < 0) {
            throw new IllegalArgumentException("artifactCount must be >= 0");
        }
        if (activeRuns < 0) {
            throw new IllegalArgumentException("activeRuns must be >= 0");
        }
        if (maxConcurrentRuns < 1) {
            throw new IllegalArgumentException("maxConcurrentRuns must be >= 1");
        }
    }

    /**
     * Derives bounded-cardinality RED (Rate, Errors, Duration) and USE (Utilization/Saturation)
     * metric samples from this Wide Structured Event.
     */
    public List<MetricSample> toRedUseMetrics() {
        Map<String, String> outcomeLabels = Map.of("outcome", outcome);
        Map<String, String> capacityLabels = Map.of("max", Integer.toString(maxConcurrentRuns));
        return List.of(
                new MetricSample("explorer_runs_total", MetricSample.Kind.COUNTER, 1.0, outcomeLabels, timestamp),
                new MetricSample(
                        "explorer_run_duration_ms",
                        MetricSample.Kind.HISTOGRAM,
                        (double) durationMs,
                        outcomeLabels,
                        timestamp),
                new MetricSample(
                        "explorer_runs_active",
                        MetricSample.Kind.GAUGE,
                        (double) activeRuns,
                        capacityLabels,
                        timestamp));
    }
}
