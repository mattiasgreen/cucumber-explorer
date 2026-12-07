package explorer.core.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Package-private RFC-8259 recursive-descent JSON parser.
 */
final class JsonParser {

    private static final int MAX_DEPTH = 64;

    private JsonParser() {}

    static JsonParseOutcome parse(String input) {
        if (input == null) {
            return new JsonParseOutcome.Invalid("JSON input must not be null", 0);
        }
        int[] cursor = {0};
        try {
            skipWhitespace(input, cursor);
            if (cursor[0] >= input.length()) {
                return new JsonParseOutcome.Invalid("Unexpected end of JSON input", cursor[0]);
            }
            JsonValue value = parseValue(input, cursor, 0);
            skipWhitespace(input, cursor);
            if (cursor[0] != input.length()) {
                return new JsonParseOutcome.Invalid(
                        "Unexpected trailing character '" + input.charAt(cursor[0]) + "'", cursor[0]);
            }
            return new JsonParseOutcome.Parsed(value);
        } catch (ParseFailure failure) {
            String message = Objects.requireNonNullElse(failure.getMessage(), "Malformed JSON");
            return new JsonParseOutcome.Invalid(message, failure.position);
        }
    }

    static boolean consumeIf(String input, int[] cursor, char expected) {
        if (cursor[0] < input.length() && input.charAt(cursor[0]) == expected) {
            cursor[0]++;
            return true;
        }
        return false;
    }

    private static JsonValue parseValue(String input, int[] cursor, int depth) {
        if (depth > MAX_DEPTH) {
            throw new ParseFailure("JSON nesting depth exceeds maximum of " + MAX_DEPTH, cursor[0]);
        }
        skipWhitespace(input, cursor);
        if (cursor[0] >= input.length()) {
            throw new ParseFailure("Unexpected end of JSON input", cursor[0]);
        }
        char c = input.charAt(cursor[0]);
        return switch (c) {
            case '{' -> parseObject(input, cursor, depth + 1);
            case '[' -> parseArray(input, cursor, depth + 1);
            case '"' -> new JsonValue.JsonString(JsonTokenParser.parseString(input, cursor));
            case 't' -> parseLiteral(input, cursor, "true", JsonValue.JsonBoolean.TRUE);
            case 'f' -> parseLiteral(input, cursor, "false", JsonValue.JsonBoolean.FALSE);
            case 'n' -> parseLiteral(input, cursor, "null", JsonValue.JsonNull.INSTANCE);
            default -> parseNumberOrFail(input, cursor, c);
        };
    }

    private static JsonValue parseNumberOrFail(String input, int[] cursor, char c) {
        if (c == '-' || JsonTokenParser.isDigit(c)) {
            return JsonTokenParser.parseNumber(input, cursor);
        }
        throw new ParseFailure("Unexpected character '" + c + "'", cursor[0]);
    }

    private static JsonValue.JsonObject parseObject(String input, int[] cursor, int depth) {
        cursor[0]++;
        skipWhitespace(input, cursor);
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        if (consumeIf(input, cursor, '}')) {
            return new JsonValue.JsonObject(fields);
        }
        while (true) {
            parseObjectEntry(input, cursor, depth, fields);
            if (consumeIf(input, cursor, '}')) {
                return new JsonValue.JsonObject(fields);
            }
            expectChar(input, cursor, ',', "Expected ',' or '}' in JSON object");
        }
    }

    private static void parseObjectEntry(String input, int[] cursor, int depth, Map<String, JsonValue> fields) {
        skipWhitespace(input, cursor);
        if (cursor[0] >= input.length() || input.charAt(cursor[0]) != '"') {
            throw new ParseFailure("Expected string key in JSON object", cursor[0]);
        }
        String key = JsonTokenParser.parseString(input, cursor);
        skipWhitespace(input, cursor);
        expectChar(input, cursor, ':', "Expected ':' after object key");
        fields.put(key, parseValue(input, cursor, depth));
        skipWhitespace(input, cursor);
    }

    private static JsonValue.JsonArray parseArray(String input, int[] cursor, int depth) {
        cursor[0]++;
        skipWhitespace(input, cursor);
        List<JsonValue> elements = new ArrayList<>();
        if (consumeIf(input, cursor, ']')) {
            return new JsonValue.JsonArray(elements);
        }
        while (true) {
            elements.add(parseValue(input, cursor, depth));
            skipWhitespace(input, cursor);
            if (consumeIf(input, cursor, ']')) {
                return new JsonValue.JsonArray(elements);
            }
            expectChar(input, cursor, ',', "Expected ',' or ']' in JSON array");
        }
    }

    private static void expectChar(String input, int[] cursor, char expected, String message) {
        if (!consumeIf(input, cursor, expected)) {
            throw new ParseFailure(message, cursor[0]);
        }
    }

    private static JsonValue parseLiteral(String input, int[] cursor, String literal, JsonValue result) {
        int start = cursor[0];
        if (!input.regionMatches(start, literal, 0, literal.length())) {
            throw new ParseFailure("Expected '" + literal + "'", start);
        }
        cursor[0] += literal.length();
        return result;
    }

    private static void skipWhitespace(String input, int[] cursor) {
        while (cursor[0] < input.length()) {
            char c = input.charAt(cursor[0]);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                cursor[0]++;
            } else {
                break;
            }
        }
    }

    static final class ParseFailure extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final int position;

        ParseFailure(String message, int position) {
            super(message, null, false, false);
            this.position = position;
        }
    }
}
