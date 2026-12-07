package explorer.core.json;

import explorer.api.Secret;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java RFC-8259 JSON parser and serializer facade with zero external dependencies.
 * Never throws unchecked exceptions on malformed JSON input; returns {@link JsonParseOutcome.Invalid}.
 */
public final class JsonCodec {

    private JsonCodec() {}

    public static JsonParseOutcome parse(String input) {
        return JsonParser.parse(input);
    }

    public static String stringify(JsonValue value) {
        Objects.requireNonNull(value, "value");
        return JsonWriter.write(value);
    }

    public static JsonValue fromJavaValue(Object value) {
        if (value == null) {
            return JsonValue.JsonNull.INSTANCE;
        }
        if (value instanceof JsonValue jv) {
            return jv;
        }
        if (value instanceof Secret<?>) {
            return new JsonValue.JsonString("[REDACTED]");
        }
        if (value instanceof String s) {
            return new JsonValue.JsonString(s);
        }
        if (value instanceof Boolean b) {
            return JsonValue.JsonBoolean.of(b);
        }
        if (value instanceof Number n) {
            return numberFromJava(n);
        }
        if (value instanceof List<?> list) {
            return arrayFromList(list);
        }
        if (value instanceof Map<?, ?> map) {
            return objectFromMap(map);
        }
        return new JsonValue.JsonString(value.toString());
    }

    public static Object toJavaValue(JsonValue value) {
        Objects.requireNonNull(value, "value");
        return switch (value) {
            case JsonValue.JsonString s -> s.value();
            case JsonValue.JsonBoolean b -> b.value();
            case JsonValue.JsonNumber n -> toJavaNumber(n.value());
            case JsonValue.JsonArray a -> toJavaList(a);
            case JsonValue.JsonObject o -> toJavaMap(o);
            case JsonValue.JsonNull ignored -> "";
        };
    }

    private static JsonValue.JsonNumber numberFromJava(Number number) {
        if (number instanceof Integer || number instanceof Long || number instanceof Short || number instanceof Byte) {
            return JsonValue.JsonNumber.of(number.longValue());
        }
        if (number instanceof BigDecimal bd) {
            return new JsonValue.JsonNumber(bd);
        }
        return JsonValue.JsonNumber.of(number.doubleValue());
    }

    private static JsonValue.JsonArray arrayFromList(List<?> list) {
        List<JsonValue> items = new ArrayList<>(list.size());
        for (Object item : list) {
            items.add(fromJavaValue(item));
        }
        return new JsonValue.JsonArray(items);
    }

    private static JsonValue.JsonObject objectFromMap(Map<?, ?> map) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() != null) {
                fields.put(entry.getKey().toString(), fromJavaValue(entry.getValue()));
            }
        }
        return new JsonValue.JsonObject(fields);
    }

    private static List<Object> toJavaList(JsonValue.JsonArray array) {
        List<Object> list = new ArrayList<>(array.elements().size());
        for (JsonValue item : array.elements()) {
            if (!(item instanceof JsonValue.JsonNull)) {
                list.add(toJavaValue(item));
            }
        }
        return List.copyOf(list);
    }

    private static Map<String, Object> toJavaMap(JsonValue.JsonObject object) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonValue> entry : object.fields().entrySet()) {
            if (!(entry.getValue() instanceof JsonValue.JsonNull)) {
                map.put(entry.getKey(), toJavaValue(entry.getValue()));
            }
        }
        return map;
    }

    private static Object toJavaNumber(BigDecimal decimal) {
        if (decimal.scale() <= 0) {
            try {
                return decimal.intValueExact();
            } catch (ArithmeticException ignored) {
                try {
                    return decimal.longValueExact();
                } catch (ArithmeticException ignoredLong) {
                    return decimal;
                }
            }
        }
        return decimal.doubleValue();
    }
}
