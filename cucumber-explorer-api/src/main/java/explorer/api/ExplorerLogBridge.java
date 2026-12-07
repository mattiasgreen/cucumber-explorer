package explorer.api;

import java.util.Objects;

/**
 * Zero-dependency bridge routing log events strictly to the active {@link RunContext}'s sink.
 * Fast no-op when invoked outside an active Run (for example, in normal CI test runs).
 */
public final class ExplorerLogBridge {

    @FunctionalInterface
    public interface EventSink {
        void accept(String level, String logger, String message);
    }

    private ExplorerLogBridge() {}

    /**
     * Emits a log event to the active Run's log sink with CRLF sanitization.
     * Returns immediately without allocating when no Run is active on the current thread.
     */
    public static void emit(String level, String logger, String message) {
        RunContext current = ExplorerContext.current();
        if (!current.isActive()) {
            return;
        }
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(logger, "logger");
        Objects.requireNonNull(message, "message");
        current.emit(sanitize(level), sanitize(logger), sanitize(message));
    }

    static String sanitize(String input) {
        if (input.indexOf('\r') < 0 && input.indexOf('\n') < 0) {
            return input;
        }
        return input.replace('\r', ' ').replace('\n', ' ');
    }
}
