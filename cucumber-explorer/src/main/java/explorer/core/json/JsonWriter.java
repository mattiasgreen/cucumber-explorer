package explorer.core.json;

import explorer.core.json.JsonValue.JsonArray;
import explorer.core.json.JsonValue.JsonBoolean;
import explorer.core.json.JsonValue.JsonNull;
import explorer.core.json.JsonValue.JsonNumber;
import explorer.core.json.JsonValue.JsonObject;
import explorer.core.json.JsonValue.JsonString;
import java.util.Map;

/**
 * Package-private RFC-8259 JSON serializer.
 */
final class JsonWriter {

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private JsonWriter() {}

    static String write(JsonValue value) {
        StringBuilder sb = new StringBuilder(128);
        writeValue(sb, value);
        return sb.toString();
    }

    private static void writeValue(StringBuilder sb, JsonValue value) {
        switch (value) {
            case JsonNull ignored -> sb.append("null");
            case JsonBoolean b -> sb.append(b.value() ? "true" : "false");
            case JsonNumber n -> sb.append(n.value().toString());
            case JsonString s -> writeString(sb, s.value());
            case JsonArray a -> writeArray(sb, a);
            case JsonObject o -> writeObject(sb, o);
        }
    }

    private static void writeArray(StringBuilder sb, JsonArray array) {
        sb.append('[');
        boolean first = true;
        for (JsonValue item : array.elements()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            writeValue(sb, item);
        }
        sb.append(']');
    }

    private static void writeObject(StringBuilder sb, JsonObject object) {
        sb.append('{');
        boolean first = true;
        for (Map.Entry<String, JsonValue> entry : object.fields().entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            writeString(sb, entry.getKey());
            sb.append(':');
            writeValue(sb, entry.getValue());
        }
        sb.append('}');
    }

    private static void writeString(StringBuilder sb, String raw) {
        sb.append('"');
        for (int i = 0; i < raw.length(); i++) {
            writeChar(sb, raw.charAt(i));
        }
        sb.append('"');
    }

    private static void writeChar(StringBuilder sb, char c) {
        switch (c) {
            case '"' -> sb.append("\\\"");
            case '\\' -> sb.append("\\\\");
            case '\b' -> sb.append("\\b");
            case '\f' -> sb.append("\\f");
            case '\n' -> sb.append("\\n");
            case '\r' -> sb.append("\\r");
            case '\t' -> sb.append("\\t");
            default -> writeOtherChar(sb, c);
        }
    }

    private static void writeOtherChar(StringBuilder sb, char c) {
        if (c < 0x20) {
            sb.append("\\u00").append(HEX[(c >>> 4) & 0x0F]).append(HEX[c & 0x0F]);
        } else {
            sb.append(c);
        }
    }
}
