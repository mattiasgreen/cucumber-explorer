package explorer.shell;

import explorer.core.telemetry.MetricSample;
import explorer.core.telemetry.RunTelemetryEvent;
import explorer.shell.ports.TelemetryPort;
import java.util.Objects;

/**
 * Humble {@link TelemetryPort} decorator that forwards all Wide Structured Events and metrics
 * to an underlying port while recording scrubbed summaries in the {@link FlightRecorder}.
 */
public final class FlightRecordingTelemetry implements TelemetryPort {

    private final TelemetryPort delegate;
    private final FlightRecorder recorder;

    public FlightRecordingTelemetry(TelemetryPort delegate, FlightRecorder recorder) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.recorder = Objects.requireNonNull(recorder, "recorder");
    }

    @Override
    public void emitWideEvent(RunTelemetryEvent event) {
        Objects.requireNonNull(event, "event");
        String summary = event.outcome() + " " + event.featureUri() + " (" + event.durationMs() + "ms)";
        recorder.record("run", summary, event.errorSummary());
        delegate.emitWideEvent(event);
    }

    @Override
    public void recordMetric(MetricSample sample) {
        Objects.requireNonNull(sample, "sample");
        delegate.recordMetric(sample);
    }
}
