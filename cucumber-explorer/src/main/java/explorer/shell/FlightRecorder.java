package explorer.shell;

import explorer.core.common.BuildProvenance;
import explorer.core.diagnostics.DiagnosticSnapshot;
import explorer.core.diagnostics.FlightRecorderState;
import explorer.shell.ports.ClockPort;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Humble Imperative Shell holder for the always-on bounded redacted Flight Recorder.
 */
public final class FlightRecorder {

    private final ClockPort clock;
    private final AtomicReference<FlightRecorderState> state;

    public FlightRecorder(ClockPort clock) {
        this(clock, FlightRecorderState.DEFAULT_CAPACITY);
    }

    public FlightRecorder(ClockPort clock, int capacity) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.state = new AtomicReference<>(FlightRecorderState.empty(capacity));
    }

    public void record(String kind, String summary, String error) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(error, "error");
        state.updateAndGet(current -> current.append(clock.now(), kind, summary, error));
    }

    public DiagnosticSnapshot snapshot(
            BuildProvenance provenance, String javaVersion, String osName, int activeRuns, int maxConcurrentRuns) {
        FlightRecorderState current = Objects.requireNonNull(state.get(), "state");
        return current.toAnonymizedSnapshot(
                provenance, javaVersion, osName, activeRuns, maxConcurrentRuns, clock.now());
    }
}
