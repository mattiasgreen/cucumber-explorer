package explorer.platform;

import explorer.core.telemetry.MetricSample;
import explorer.core.telemetry.RunTelemetryEvent;
import explorer.shell.ports.TelemetryPort;
import java.io.PrintStream;
import java.util.Map;
import java.util.Objects;

/**
 * Structured single-line JSON {@link TelemetryPort} writing Wide Structured Events
 * and RED/USE metrics to a {@link PrintStream} (defaults to {@code System.out}).
 */
public final class StructuredStdoutTelemetry implements TelemetryPort {

    private final PrintStream out;

    public StructuredStdoutTelemetry() {
        this(System.out);
    }

    public StructuredStdoutTelemetry(PrintStream out) {
        this.out = Objects.requireNonNull(out, "out");
    }

    @Override
    public void emitWideEvent(RunTelemetryEvent event) {
        Objects.requireNonNull(event, "event");
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\"type\":\"wide_event\"");
        appendField(sb, "runId", event.runId());
        appendField(sb, "traceparent", event.traceparent());
        appendField(sb, "featureUri", event.featureUri());
        appendField(sb, "scenarioName", event.scenarioName());
        appendNumber(sb, "stopAtStep", event.stopAtStep());
        sb.append(",\"teardownEnabled\":").append(event.teardownEnabled());
        appendField(sb, "outcome", event.outcome());
        appendNumber(sb, "durationMs", event.durationMs());
        appendNumber(sb, "stepsPassed", event.stepCounts().passed());
        appendNumber(sb, "stepsFailed", event.stepCounts().failed());
        appendNumber(sb, "stepsSkipped", event.stepCounts().skipped());
        appendNumber(sb, "artifactCount", event.artifactCount());
        appendNumber(sb, "activeRuns", event.activeRuns());
        appendNumber(sb, "maxConcurrentRuns", event.maxConcurrentRuns());
        appendField(sb, "errorSummary", event.errorSummary());
        appendField(sb, "timestamp", event.timestamp().toString());
        sb.append('}');
        out.println(sb);
    }

    @Override
    public void recordMetric(MetricSample sample) {
        Objects.requireNonNull(sample, "sample");
        StringBuilder sb = new StringBuilder(160);
        sb.append("{\"type\":\"metric\"");
        appendField(sb, "name", sample.name());
        appendField(sb, "kind", sample.kind().name());
        sb.append(",\"value\":").append(sample.value());
        sb.append(",\"labels\":{");
        boolean first = true;
        for (Map.Entry<String, String> entry : sample.labels().entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(escapeJson(entry.getKey())).append("\":\"");
            sb.append(escapeJson(entry.getValue())).append('"');
        }
        sb.append('}');
        appendField(sb, "timestamp", sample.timestamp().toString());
        sb.append('}');
        out.println(sb);
    }

    private static void appendField(StringBuilder sb, String key, String value) {
        sb.append(",\"").append(key).append("\":\"").append(escapeJson(value)).append('"');
    }

    private static void appendNumber(StringBuilder sb, String key, long value) {
        sb.append(",\"").append(key).append("\":").append(value);
    }

    private static String escapeJson(String raw) {
        StringBuilder escaped = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\r', '\n' -> escaped.append(' ');
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) {
                        escaped.append(' ');
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }
}
