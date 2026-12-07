package explorer.shell.ports;

import explorer.core.telemetry.MetricSample;
import explorer.core.telemetry.RunTelemetryEvent;

/**
 * Narrow driven port for emitting Wide Structured Events and RED/USE metric samples.
 */
public interface TelemetryPort {

    void emitWideEvent(RunTelemetryEvent event);

    void recordMetric(MetricSample sample);
}
