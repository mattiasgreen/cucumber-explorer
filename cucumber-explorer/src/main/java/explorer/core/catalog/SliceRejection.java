package explorer.core.catalog;

import java.util.Objects;

/**
 * Typed rejection when a {@code Slice} cannot be synthesized (for example, {@code stopAtStep < 1},
 * an empty scenario, or an out-of-range {@code exampleIndex}).
 */
public record SliceRejection(String reason) implements SliceOutcome {

    public SliceRejection {
        Objects.requireNonNull(reason, "reason");
        if (reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
    }
}
