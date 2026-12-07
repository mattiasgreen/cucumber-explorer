package explorer.core.diagnostics;

import explorer.core.common.BuildProvenance;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable bounded ring-buffer state for the always-on redacted Flight Recorder.
 */
public record FlightRecorderState(int capacity, List<FlightEntry> entries) {

    public static final int DEFAULT_CAPACITY = 200;

    public FlightRecorderState {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be >= 1");
        }
        Objects.requireNonNull(entries, "entries");
        if (entries.size() > capacity) {
            entries = List.copyOf(entries.subList(entries.size() - capacity, entries.size()));
        } else {
            entries = List.copyOf(entries);
        }
    }

    public static FlightRecorderState empty() {
        return empty(DEFAULT_CAPACITY);
    }

    public static FlightRecorderState empty(int capacity) {
        return new FlightRecorderState(capacity, List.of());
    }

    public FlightRecorderState append(Instant timestamp, String kind, String summary, String error) {
        FlightEntry entry = new FlightEntry(timestamp, kind, summary, error);
        int start = entries.size() >= capacity ? entries.size() - capacity + 1 : 0;
        List<FlightEntry> next = new ArrayList<>(Math.min(entries.size() + 1, capacity));
        for (int i = start; i < entries.size(); i++) {
            next.add(entries.get(i));
        }
        next.add(entry);
        return new FlightRecorderState(capacity, next);
    }

    public DiagnosticSnapshot toAnonymizedSnapshot(
            BuildProvenance provenance,
            String javaVersion,
            String osName,
            int activeRuns,
            int maxConcurrentRuns,
            Instant capturedAt) {
        return new DiagnosticSnapshot(
                provenance, javaVersion, osName, activeRuns, maxConcurrentRuns, capturedAt, entries);
    }
}
