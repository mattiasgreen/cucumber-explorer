package explorer.core.catalog;

import java.util.Objects;

/**
 * Typed Gherkin syntax error surfaced in the {@link Catalog} without failing valid features.
 */
public record CatalogParseError(String uri, int line, int column, String message) {

    public CatalogParseError {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(message, "message");
        if (line < 0) {
            throw new IllegalArgumentException("line must be >= 0");
        }
        if (column < 0) {
            throw new IllegalArgumentException("column must be >= 0");
        }
    }
}
