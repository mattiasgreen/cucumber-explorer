package explorer.api;

import java.util.Objects;

/**
 * Named output (copyable text value or clickable link) recorded by step definitions during a Run
 * and displayed on the Handoff Card.
 */
public sealed interface Artifact permits Artifact.Value, Artifact.Link {

    String label();

    record Value(String label, String value) implements Artifact {
        public Value {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(value, "value");
            if (label.isBlank()) {
                throw new IllegalArgumentException("Artifact label must not be blank");
            }
        }
    }

    record Link(String label, String url) implements Artifact {
        public Link {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(url, "url");
            if (label.isBlank()) {
                throw new IllegalArgumentException("Artifact label must not be blank");
            }
            if (url.isBlank()) {
                throw new IllegalArgumentException("Artifact url must not be blank");
            }
        }
    }
}
