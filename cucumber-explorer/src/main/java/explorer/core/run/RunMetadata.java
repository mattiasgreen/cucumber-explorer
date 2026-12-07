package explorer.core.run;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable metadata identifying an accepted Run for telemetry and event correlation.
 */
public record RunMetadata(
        String runId,
        String traceparent,
        String featureUri,
        String scenarioName,
        int stopAtStep,
        boolean teardownEnabled) {

    public RunMetadata {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(traceparent, "traceparent");
        Objects.requireNonNull(featureUri, "featureUri");
        Objects.requireNonNull(scenarioName, "scenarioName");
        if (stopAtStep < 1) {
            throw new IllegalArgumentException("stopAtStep must be >= 1");
        }
    }

    public RunEvent.RunStarted toStartedEvent(Instant timestamp) {
        return new RunEvent.RunStarted(
                runId, featureUri, scenarioName, stopAtStep, teardownEnabled, traceparent, timestamp);
    }
}
