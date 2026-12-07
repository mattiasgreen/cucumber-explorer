package explorer.api;

import java.util.Objects;
import java.util.concurrent.Callable;

/**
 * Static accessor for the active {@link RunContext} backed by an {@link InheritableThreadLocal}.
 * Outside an active Run (for example, in normal CI JUnit runs), {@link #current()} returns a safe
 * inactive default with Teardown enabled, empty Run Parameters, and no-op Artifact/log recording.
 */
public final class ExplorerContext {

    private static final InheritableThreadLocal<RunContext> CURRENT = new InheritableThreadLocal<>();

    private ExplorerContext() {}

    public static RunContext current() {
        RunContext context = CURRENT.get();
        return context != null ? context : InactiveRunContext.INSTANCE;
    }

    public static void runWith(RunContext context, Runnable action) {
        Objects.requireNonNull(action, "action");
        try (Scope ignored = enter(context)) {
            action.run();
        }
    }

    public static <T> T callWith(RunContext context, Callable<T> action) throws Exception {
        Objects.requireNonNull(action, "action");
        try (Scope ignored = enter(context)) {
            return action.call();
        }
    }

    private static Scope enter(RunContext context) {
        Objects.requireNonNull(context, "context");
        RunContext previous = CURRENT.get();
        if (context.isActive()) {
            CURRENT.set(context);
        } else {
            CURRENT.remove();
        }
        return () -> {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        };
    }

    @FunctionalInterface
    private interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
