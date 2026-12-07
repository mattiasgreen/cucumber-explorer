package explorer.api;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * Run-scoped handle read by consumer step definitions and hooks to inspect Run Parameter values,
 * check Teardown, record Artifacts, and emit Run logs.
 */
public sealed interface RunContext permits ActiveRunContext, InactiveRunContext {

    boolean isActive();

    boolean isTeardownEnabled();

    Optional<String> stringParam(String name);

    String stringParam(String name, String defaultValue);

    Optional<Boolean> booleanParam(String name);

    boolean booleanParam(String name, boolean defaultValue);

    List<String> listParam(String name);

    List<String> listParam(String name, List<String> defaultValue);

    Optional<Secret<String>> secretParam(String name);

    /**
     * Returns all non-secret string/scalar parameters whose name starts with {@code prefix},
     * with {@code prefix} stripped from the returned keys.
     */
    Map<String, String> paramsWithPrefix(String prefix);

    void record(String label, String value);

    void recordLink(String label, String url);

    List<Artifact> artifacts();

    void log(String message);

    /**
     * Routes a structured log event to the Run's sink (no-op when inactive).
     */
    void emit(String level, String logger, String message);

    /**
     * Wraps a {@link Runnable} so it executes with this {@link RunContext} bound on pooled threads.
     */
    default Runnable wrap(Runnable task) {
        Objects.requireNonNull(task, "task");
        return () -> ExplorerContext.runWith(this, task);
    }

    /**
     * Wraps a {@link Callable} so it executes with this {@link RunContext} bound on pooled threads.
     */
    default <T> Callable<T> wrap(Callable<T> task) {
        Objects.requireNonNull(task, "task");
        return () -> ExplorerContext.callWith(this, task);
    }

    static RunContext inactive() {
        return InactiveRunContext.INSTANCE;
    }

    static RunContext create(
            boolean teardownEnabled, Map<String, Object> parameters, ExplorerLogBridge.EventSink logSink) {
        return new ActiveRunContext(teardownEnabled, parameters, logSink);
    }

    static RunContext create(boolean teardownEnabled, Map<String, Object> parameters, Consumer<String> messageSink) {
        Objects.requireNonNull(messageSink, "messageSink");
        return new ActiveRunContext(
                teardownEnabled, parameters, (level, logger, message) -> messageSink.accept(message));
    }
}
