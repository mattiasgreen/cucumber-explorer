package explorer.core.diagnostics;

import java.time.Instant;
import java.util.Objects;

/**
 * Single scrubbed entry captured by the bounded Flight Recorder ring buffer.
 */
public record FlightEntry(Instant timestamp, String kind, String summary, String error) {

    public FlightEntry {
        Objects.requireNonNull(timestamp, "timestamp");
        kind = DiagnosticRedactor.redact(Objects.requireNonNull(kind, "kind"));
        summary = DiagnosticRedactor.redact(Objects.requireNonNull(summary, "summary"));
        error = DiagnosticRedactor.redact(Objects.requireNonNull(error, "error"));
    }
}
