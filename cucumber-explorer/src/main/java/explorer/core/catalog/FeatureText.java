package explorer.core.catalog;

import java.util.Objects;

/**
 * Pure value representing the raw Gherkin text loaded from a {@code .feature} source.
 */
public record FeatureText(String uri, String content) {

    public FeatureText {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(content, "content");
        if (uri.isBlank()) {
            throw new IllegalArgumentException("uri must not be blank");
        }
    }
}
