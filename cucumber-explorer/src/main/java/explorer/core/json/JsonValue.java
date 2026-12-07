package explorer.core.json;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable algebraic representation of an RFC-8259 JSON value.
 */
public sealed interface JsonValue
        permits JsonValue.JsonObject,
                JsonValue.JsonArray,
                JsonValue.JsonString,
                JsonValue.JsonNumber,
                JsonValue.JsonBoolean,
                JsonValue.JsonNull {

    record JsonObject(Map<String, JsonValue> fields) implements JsonValue {
        public JsonObject {
            Objects.requireNonNull(fields, "fields");
            Map<String, JsonValue> copy = new LinkedHashMap<>();
            for (Map.Entry<String, JsonValue> entry : fields.entrySet()) {
                copy.put(
                        Objects.requireNonNull(entry.getKey(), "json key"),
                        Objects.requireNonNull(entry.getValue(), "json value"));
            }
            fields = Collections.unmodifiableMap(copy);
        }

        public static JsonObject empty() {
            return new JsonObject(Map.of());
        }

        public Optional<JsonValue> get(String key) {
            Objects.requireNonNull(key, "key");
            return Optional.ofNullable(fields.get(key));
        }

        public Optional<String> string(String key) {
            JsonValue val = fields.get(key);
            return val instanceof JsonString s ? Optional.of(s.value()) : Optional.empty();
        }

        public Optional<Integer> intValue(String key) {
            JsonValue val = fields.get(key);
            if (val instanceof JsonNumber n) {
                try {
                    return Optional.of(n.value().intValueExact());
                } catch (ArithmeticException ignored) {
                    return Optional.empty();
                }
            }
            return Optional.empty();
        }

        public Optional<Boolean> booleanValue(String key) {
            JsonValue val = fields.get(key);
            return val instanceof JsonBoolean b ? Optional.of(b.value()) : Optional.empty();
        }

        public Optional<JsonObject> object(String key) {
            JsonValue val = fields.get(key);
            return val instanceof JsonObject obj ? Optional.of(obj) : Optional.empty();
        }

        public Optional<JsonArray> array(String key) {
            JsonValue val = fields.get(key);
            return val instanceof JsonArray arr ? Optional.of(arr) : Optional.empty();
        }
    }

    record JsonArray(List<JsonValue> elements) implements JsonValue {
        public JsonArray {
            elements = List.copyOf(Objects.requireNonNull(elements, "elements"));
        }

        public static JsonArray empty() {
            return new JsonArray(List.of());
        }
    }

    record JsonString(String value) implements JsonValue {
        public JsonString {
            Objects.requireNonNull(value, "value");
        }
    }

    record JsonNumber(BigDecimal value) implements JsonValue {
        public JsonNumber {
            Objects.requireNonNull(value, "value");
        }

        public static JsonNumber of(long value) {
            return new JsonNumber(BigDecimal.valueOf(value));
        }

        public static JsonNumber of(double value) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("JSON numbers must be finite: " + value);
            }
            return new JsonNumber(BigDecimal.valueOf(value));
        }
    }

    record JsonBoolean(boolean value) implements JsonValue {
        public static final JsonBoolean TRUE = new JsonBoolean(true);
        public static final JsonBoolean FALSE = new JsonBoolean(false);

        public static JsonBoolean of(boolean value) {
            return value ? TRUE : FALSE;
        }
    }

    final class JsonNull implements JsonValue {
        public static final JsonNull INSTANCE = new JsonNull();

        private JsonNull() {}

        @Override
        public String toString() {
            return "JsonNull";
        }
    }
}
