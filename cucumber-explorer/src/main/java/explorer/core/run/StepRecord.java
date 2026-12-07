package explorer.core.run;

import java.util.Objects;

/**
 * Immutable snapshot of one step's execution state within a Run.
 */
public record StepRecord(
        int index,
        String keyword,
        String text,
        StepStatus status,
        long durationMs,
        String errorMessage,
        String stackTrace) {

    public StepRecord {
        validateIdentity(index, keyword, text);
        validateOutcome(status, durationMs, errorMessage, stackTrace);
    }

    static void validateIdentity(int index, String keyword, String text) {
        if (index < 1) {
            throw new IllegalArgumentException("Step index must be >= 1");
        }
        Objects.requireNonNull(keyword, "keyword");
        Objects.requireNonNull(text, "text");
    }

    static void validateOutcome(StepStatus status, long durationMs, String errorMessage, String stackTrace) {
        Objects.requireNonNull(status, "status");
        if (durationMs < 0) {
            throw new IllegalArgumentException("durationMs must be >= 0");
        }
        Objects.requireNonNull(errorMessage, "errorMessage");
        Objects.requireNonNull(stackTrace, "stackTrace");
    }
}
