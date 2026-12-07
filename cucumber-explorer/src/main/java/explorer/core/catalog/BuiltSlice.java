package explorer.core.catalog;

import explorer.api.SliceDescriptor;
import java.util.Objects;

/**
 * Successfully synthesized in-memory {@code Slice} pairing its {@link SliceDescriptor}
 * (active steps {@code 1..N} only) with valid Gherkin {@code .feature} text.
 */
public record BuiltSlice(SliceDescriptor descriptor, String gherkinText) implements SliceOutcome {

    public BuiltSlice {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(gherkinText, "gherkinText");
    }
}
