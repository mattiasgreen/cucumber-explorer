package explorer.core.telemetry;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable RED/USE metric sample with CRLF-sanitized name and bounded-cardinality labels.
 */
public record MetricSample(
        String name, Kind kind, double value, Map<String, String> labels, Instant timestamp) {

    public enum Kind {
        COUNTER,
        GAUGE,
        HISTOGRAM
    }

    public MetricSample {
        name = TelemetrySanitizer.sanitize(Objects.requireNonNull(name, "name")).trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("MetricSample name must not be blank");
        }
        Objects.requireNonNull(kind, "kind");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("MetricSample value must be finite");
        }
        Objects.requireNonNull(labels, "labels");
        Objects.requireNonNull(timestamp, "timestamp");

        Map<String, String> sanitized = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : labels.entrySet()) {
            String k = TelemetrySanitizer.sanitize(Objects.requireNonNull(entry.getKey(), "label key")).trim();
            String v = TelemetrySanitizer.sanitize(Objects.requireNonNull(entry.getValue(), "label value"));
            if (!k.isEmpty()) {
                sanitized.put(k, v);
            }
        }
        labels = Collections.unmodifiableMap(sanitized);
    }
}
