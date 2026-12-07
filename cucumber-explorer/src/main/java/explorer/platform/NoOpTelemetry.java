package explorer.platform;

import explorer.core.telemetry.MetricSample;
import explorer.core.telemetry.RunTelemetryEvent;
import explorer.shell.ports.TelemetryPort;

/**
 * Zero-overhead no-op {@link TelemetryPort}.
 */
public final class NoOpTelemetry implements TelemetryPort {

    @Override
    public void emitWideEvent(RunTelemetryEvent event) {
        // Intentionally no-op.
    }

    @Override
    public void recordMetric(MetricSample sample) {
        // Intentionally no-op.
    }
}
