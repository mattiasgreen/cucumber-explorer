package explorer.core.run;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of active Run cancellation handles and Run lifecycle states,
 * swapped atomically via a single {@code AtomicReference<ActiveRuns>} in {@code ExplorerRuntime}.
 */
public record ActiveRuns(Map<String, Runnable> cancelHandles, Map<String, RunState> states) {

    private static final ActiveRuns EMPTY = new ActiveRuns(Map.of(), Map.of());

    public ActiveRuns {
        Objects.requireNonNull(cancelHandles, "cancelHandles");
        Objects.requireNonNull(states, "states");
        cancelHandles = Collections.unmodifiableMap(new LinkedHashMap<>(cancelHandles));
        states = Collections.unmodifiableMap(new LinkedHashMap<>(states));
    }

    public static ActiveRuns empty() {
        return EMPTY;
    }

    public int activeCount() {
        return cancelHandles.size();
    }

    public boolean isSaturated(int maxConcurrentRuns) {
        return cancelHandles.size() >= maxConcurrentRuns;
    }

    public ActiveRuns reserve(String runId, Runnable cancelHandle) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(cancelHandle, "cancelHandle");
        Map<String, Runnable> nextHandles = new LinkedHashMap<>(cancelHandles);
        nextHandles.put(runId, cancelHandle);
        Map<String, RunState> nextStates = new LinkedHashMap<>(states);
        nextStates.put(runId, RunState.Idle.INSTANCE);
        return new ActiveRuns(nextHandles, nextStates);
    }

    public ActiveRuns applyEvent(String runId, RunEvent event) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(event, "event");
        RunState current = states.getOrDefault(runId, RunState.Idle.INSTANCE);
        RunState next = RunStateMachine.step(current, event);
        Map<String, RunState> nextStates = new LinkedHashMap<>(states);
        nextStates.put(runId, next);
        return new ActiveRuns(cancelHandles, nextStates);
    }

    public ActiveRuns complete(String runId, RunEvent terminalEvent) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(terminalEvent, "terminalEvent");
        Map<String, Runnable> nextHandles = new LinkedHashMap<>(cancelHandles);
        nextHandles.remove(runId);
        RunState current = states.getOrDefault(runId, RunState.Idle.INSTANCE);
        RunState next = RunStateMachine.step(current, terminalEvent);
        Map<String, RunState> nextStates = new LinkedHashMap<>(states);
        nextStates.put(runId, next);
        return new ActiveRuns(nextHandles, nextStates);
    }

    public Optional<Runnable> cancelHandle(String runId) {
        Objects.requireNonNull(runId, "runId");
        return Optional.ofNullable(cancelHandles.get(runId));
    }

    public Optional<RunState> stateOf(String runId) {
        Objects.requireNonNull(runId, "runId");
        return Optional.ofNullable(states.get(runId));
    }
}
