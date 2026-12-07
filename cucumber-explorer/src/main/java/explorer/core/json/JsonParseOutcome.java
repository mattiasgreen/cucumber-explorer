package explorer.core.json;

import java.util.Objects;

/**
 * Typed outcome of parsing a JSON payload.
 */
public sealed interface JsonParseOutcome permits JsonParseOutcome.Parsed, JsonParseOutcome.Invalid {

    record Parsed(JsonValue value) implements JsonParseOutcome {
        public Parsed {
            Objects.requireNonNull(value, "value");
        }
    }

    record Invalid(String message, int position) implements JsonParseOutcome {
        public Invalid {
            Objects.requireNonNull(message, "message");
            if (position < 0) {
                throw new IllegalArgumentException("position must be >= 0");
            }
        }
    }
}
