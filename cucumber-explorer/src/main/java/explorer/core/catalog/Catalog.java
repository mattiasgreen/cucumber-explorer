package explorer.core.catalog;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable read-only index of discovered Gherkin features and any isolated parse errors.
 */
public record Catalog(List<FeatureEntry> features, List<CatalogParseError> parseErrors) {

    public Catalog {
        features = List.copyOf(Objects.requireNonNull(features, "features"));
        parseErrors = List.copyOf(Objects.requireNonNull(parseErrors, "parseErrors"));
    }

    public Optional<FeatureEntry> findFeature(String uri) {
        Objects.requireNonNull(uri, "uri");
        return features.stream().filter(f -> f.uri().equals(uri)).findFirst();
    }
}
