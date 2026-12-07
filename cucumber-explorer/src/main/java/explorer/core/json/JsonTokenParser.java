package explorer.core.json;

import java.math.BigDecimal;

/**
 * Package-private string and number token parsers for {@link JsonParser}.
 */
final class JsonTokenParser {

    private static final String ESCAPE_KEYS = "\"\\/bfnrt";
    private static final String ESCAPE_VALS = "\"\\/\b\f\n\r\t";

    private JsonTokenParser() {}

    static String parseString(String input, int[] cursor) {
        cursor[0]++;
        StringBuilder sb = new StringBuilder();
        while (cursor[0] < input.length()) {
            char c = input.charAt(cursor[0]++);
            if (c == '"') {
                return sb.toString();
            }
            if (c < 0x20) {
                throw new JsonParser.ParseFailure("Unescaped control character in JSON string", cursor[0] - 1);
            }
            sb.append(c == '\\' ? parseEscape(input, cursor) : c);
        }
        throw new JsonParser.ParseFailure("Unterminated JSON string", cursor[0]);
    }

    static JsonValue.JsonNumber parseNumber(String input, int[] cursor) {
        int start = cursor[0];
        consumeSign(input, cursor, start);
        consumeIntegerPart(input, cursor, start);
        consumeFractionPart(input, cursor);
        consumeExponentPart(input, cursor);
        String raw = input.substring(start, cursor[0]);
        try {
            return new JsonValue.JsonNumber(new BigDecimal(raw));
        } catch (NumberFormatException ex) {
            throw new JsonParser.ParseFailure("Invalid number: " + raw, start);
        }
    }

    static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static char parseEscape(String input, int[] cursor) {
        if (cursor[0] >= input.length()) {
            throw new JsonParser.ParseFailure("Unterminated escape sequence", cursor[0]);
        }
        char esc = input.charAt(cursor[0]++);
        if (esc == 'u') {
            return parseUnicodeEscape(input, cursor);
        }
        int idx = ESCAPE_KEYS.indexOf(esc);
        if (idx >= 0) {
            return ESCAPE_VALS.charAt(idx);
        }
        throw new JsonParser.ParseFailure("Invalid escape sequence '\\" + esc + "'", cursor[0] - 1);
    }

    private static char parseUnicodeEscape(String input, int[] cursor) {
        if (cursor[0] + 4 > input.length()) {
            throw new JsonParser.ParseFailure("Incomplete unicode escape", cursor[0]);
        }
        int codeUnit = 0;
        for (int i = 0; i < 4; i++) {
            char h = input.charAt(cursor[0]++);
            int digit = Character.digit(h, 16);
            if (digit < 0) {
                throw new JsonParser.ParseFailure("Invalid hex digit in unicode escape: '" + h + "'", cursor[0] - 1);
            }
            codeUnit = (codeUnit << 4) | digit;
        }
        return (char) codeUnit;
    }

    private static void consumeSign(String input, int[] cursor, int start) {
        if (input.charAt(cursor[0]) == '-') {
            cursor[0]++;
            if (cursor[0] >= input.length()) {
                throw new JsonParser.ParseFailure("Invalid number: trailing '-'", start);
            }
        }
    }

    private static void consumeIntegerPart(String input, int[] cursor, int start) {
        char first = input.charAt(cursor[0]);
        if (first == '0') {
            cursor[0]++;
            if (cursor[0] < input.length() && isDigit(input.charAt(cursor[0]))) {
                throw new JsonParser.ParseFailure("Invalid number: leading zero", start);
            }
            return;
        }
        if (first < '1' || first > '9') {
            throw new JsonParser.ParseFailure("Invalid number", start);
        }
        consumeDigits(input, cursor);
    }

    private static void consumeFractionPart(String input, int[] cursor) {
        if (!JsonParser.consumeIf(input, cursor, '.')) {
            return;
        }
        if (cursor[0] >= input.length() || !isDigit(input.charAt(cursor[0]))) {
            throw new JsonParser.ParseFailure("Invalid number: expected digit after '.'", cursor[0]);
        }
        consumeDigits(input, cursor);
    }

    private static void consumeExponentPart(String input, int[] cursor) {
        if (cursor[0] >= input.length()) {
            return;
        }
        char exp = input.charAt(cursor[0]);
        if (exp != 'e' && exp != 'E') {
            return;
        }
        cursor[0]++;
        JsonParser.consumeIf(input, cursor, '+');
        JsonParser.consumeIf(input, cursor, '-');
        if (cursor[0] >= input.length() || !isDigit(input.charAt(cursor[0]))) {
            throw new JsonParser.ParseFailure("Invalid number: expected digit in exponent", cursor[0]);
        }
        consumeDigits(input, cursor);
    }

    private static void consumeDigits(String input, int[] cursor) {
        while (cursor[0] < input.length() && isDigit(input.charAt(cursor[0]))) {
            cursor[0]++;
        }
    }
}
