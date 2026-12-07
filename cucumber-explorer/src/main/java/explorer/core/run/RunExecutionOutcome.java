package explorer.core.run;

import java.util.Objects;

/**
 * Terminal outcome returned by {@code CucumberRunnerPort} after executing a single Slice.
 */
public record RunExecutionOutcome(boolean passed, boolean cancelled, String errorMessage) {

    public RunExecutionOutcome {
        Objects.requireNonNull(errorMessage, "errorMessage");
    }

    public static RunExecutionOutcome passedOutcome() {
        return new RunExecutionOutcome(true, false, "");
    }

    public static RunExecutionOutcome failedOutcome(String errorMessage) {
        return new RunExecutionOutcome(false, false, Objects.requireNonNull(errorMessage, "errorMessage"));
    }

    public static RunExecutionOutcome cancelledOutcome(String reason) {
        return new RunExecutionOutcome(false, true, Objects.requireNonNull(reason, "reason"));
    }
}
