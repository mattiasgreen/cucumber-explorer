package explorer.core.run;

import explorer.api.Artifact;
import explorer.core.telemetry.TelemetrySanitizer;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Sealed algebraic hierarchy of immutable lifecycle events emitted during a Run.
 */
public sealed interface RunEvent
        permits RunEvent.RunStarted,
                RunEvent.StepStarted,
                RunEvent.StepFinished,
                RunEvent.LogLine,
                RunEvent.RunFinished,
                RunEvent.RunCancelled {

    String runId();

    Instant timestamp();

    String eventType();

    record RunStarted(
            String runId,
            String featureUri,
            String scenarioName,
            int stopAtStep,
            boolean teardownEnabled,
            String traceparent,
            Instant timestamp)
            implements RunEvent {

        public RunStarted {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(featureUri, "featureUri");
            Objects.requireNonNull(scenarioName, "scenarioName");
            if (stopAtStep < 1) {
                throw new IllegalArgumentException("stopAtStep must be >= 1");
            }
            Objects.requireNonNull(traceparent, "traceparent");
            Objects.requireNonNull(timestamp, "timestamp");
        }

        @Override
        public String eventType() {
            return "run_started";
        }
    }

    record StepStarted(String runId, int index, String keyword, String text, Instant timestamp) implements RunEvent {

        public StepStarted {
            Objects.requireNonNull(runId, "runId");
            if (index < 1) {
                throw new IllegalArgumentException("Step index must be >= 1");
            }
            Objects.requireNonNull(keyword, "keyword");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(timestamp, "timestamp");
        }

        @Override
        public String eventType() {
            return "step_started";
        }
    }

    record StepFinished(
            String runId,
            int index,
            String keyword,
            String text,
            StepStatus status,
            long durationMs,
            String errorMessage,
            String stackTrace,
            Instant timestamp)
            implements RunEvent {

        public StepFinished {
            Objects.requireNonNull(runId, "runId");
            StepRecord.validateIdentity(index, keyword, text);
            StepRecord.validateOutcome(status, durationMs, errorMessage, stackTrace);
            Objects.requireNonNull(timestamp, "timestamp");
        }

        @Override
        public String eventType() {
            return "step_finished";
        }
    }

    record LogLine(String runId, String level, String logger, String message, Instant timestamp) implements RunEvent {

        public LogLine {
            Objects.requireNonNull(runId, "runId");
            level = TelemetrySanitizer.sanitize(Objects.requireNonNull(level, "level"));
            logger = TelemetrySanitizer.sanitize(Objects.requireNonNull(logger, "logger"));
            message = TelemetrySanitizer.sanitize(Objects.requireNonNull(message, "message"));
            Objects.requireNonNull(timestamp, "timestamp");
        }

        @Override
        public String eventType() {
            return "log_line";
        }
    }

    record RunFinished(
            String runId, boolean passed, String errorMessage, List<Artifact> artifacts, Instant timestamp)
            implements RunEvent {

        public RunFinished {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(errorMessage, "errorMessage");
            artifacts = List.copyOf(Objects.requireNonNull(artifacts, "artifacts"));
            Objects.requireNonNull(timestamp, "timestamp");
        }

        @Override
        public String eventType() {
            return "run_finished";
        }
    }

    record RunCancelled(String runId, String reason, List<Artifact> artifacts, Instant timestamp) implements RunEvent {

        public RunCancelled {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(reason, "reason");
            artifacts = List.copyOf(Objects.requireNonNull(artifacts, "artifacts"));
            Objects.requireNonNull(timestamp, "timestamp");
        }

        @Override
        public String eventType() {
            return "run_cancelled";
        }
    }
}
