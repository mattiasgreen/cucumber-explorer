package explorer.core.diagnostics;

import explorer.core.common.BuildProvenance;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Anonymized, copy-ready diagnostic snapshot produced from the Flight Recorder ring buffer.
 */
public record DiagnosticSnapshot(
        BuildProvenance provenance,
        String javaVersion,
        String osName,
        int activeRuns,
        int maxConcurrentRuns,
        Instant capturedAt,
        List<FlightEntry> entries) {

    public DiagnosticSnapshot {
        Objects.requireNonNull(provenance, "provenance");
        javaVersion = DiagnosticRedactor.redact(Objects.requireNonNull(javaVersion, "javaVersion"));
        osName = DiagnosticRedactor.redact(Objects.requireNonNull(osName, "osName"));
        if (activeRuns < 0 || maxConcurrentRuns < 1) {
            throw new IllegalArgumentException("Invalid run counts for DiagnosticSnapshot");
        }
        Objects.requireNonNull(capturedAt, "capturedAt");
        entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
    }
}
