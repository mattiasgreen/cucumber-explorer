package explorer.core.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.api.Secret;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class JsonCodecTest {

    @Test
    void roundTripsComplexNestedDocumentWithEscapesAndUnicode() {
        Map<String, JsonValue> rootFields = new LinkedHashMap<>();
        rootFields.put("text", new JsonValue.JsonString("line1\n\"quoted\"\t\\slash\b\f\r\u0007\u2603"));
        rootFields.put("intNum", JsonValue.JsonNumber.of(42));
        rootFields.put("negNum", JsonValue.JsonNumber.of(-17));
        rootFields.put("floatNum", new JsonValue.JsonNumber(new BigDecimal("3.14e-2")));
        rootFields.put("flagTrue", JsonValue.JsonBoolean.TRUE);
        rootFields.put("flagFalse", JsonValue.JsonBoolean.FALSE);
        rootFields.put("empty", JsonValue.JsonNull.INSTANCE);
        rootFields.put(
                "list",
                new JsonValue.JsonArray(List.of(
                        new JsonValue.JsonString("a"),
                        JsonValue.JsonNumber.of(1),
                        JsonValue.JsonObject.empty(),
                        JsonValue.JsonArray.empty())));
        JsonValue.JsonObject original = new JsonValue.JsonObject(rootFields);

        String json = JsonCodec.stringify(original);
        assertTrue(json.contains("\\u0007"));
        assertTrue(json.contains("\\n"));
        assertTrue(json.contains("\\\"quoted\\\""));

        JsonParseOutcome outcome = JsonCodec.parse(json);
        JsonParseOutcome.Parsed parsed = assertInstanceOf(JsonParseOutcome.Parsed.class, outcome);
        JsonValue.JsonObject obj = assertInstanceOf(JsonValue.JsonObject.class, parsed.value());
        assertEquals("line1\n\"quoted\"\t\\slash\b\f\r\u0007\u2603", obj.string("text").orElseThrow());
        assertEquals(Optional.of(42), obj.intValue("intNum"));
        assertEquals(Optional.of(-17), obj.intValue("negNum"));
        assertEquals(Optional.of(true), obj.booleanValue("flagTrue"));
        assertEquals(Optional.of(false), obj.booleanValue("flagFalse"));
        assertEquals(Optional.of(JsonValue.JsonNull.INSTANCE), obj.get("empty"));
        assertEquals(4, obj.array("list").orElseThrow().elements().size());
    }

    @Test
    void parsesEscapedForwardSlashAndUnicodeEscapes() {
        JsonParseOutcome outcome = JsonCodec.parse("{\"slash\":\"a\\/b\",\"hex\":\"\\u0041\\u0042\",\"exp\":1E+2}");
        JsonParseOutcome.Parsed parsed = assertInstanceOf(JsonParseOutcome.Parsed.class, outcome);
        JsonValue.JsonObject obj = assertInstanceOf(JsonValue.JsonObject.class, parsed.value());
        assertEquals("a/b", obj.string("slash").orElseThrow());
        assertEquals("AB", obj.string("hex").orElseThrow());
        assertEquals(100, obj.intValue("exp").orElseThrow());
    }

    @Test
    void rejectsMalformedPayloadsWithTypedInvalidOutcome() {
        List<String> badInputs = List.of(
                "",
                "   ",
                "{",
                "{\"a\":1,}",
                "{\"a\" 1}",
                "{123:1}",
                "[1,2,]",
                "[1 2]",
                "\"unterminated",
                "\"bad\ncontrol\"",
                "\"bad\\xescape\"",
                "\"\\u123\"",
                "\"\\u123G\"",
                "\"trailing\\",
                "01",
                "-",
                "1.",
                "1e",
                "1e+",
                "tru",
                "fals",
                "nul",
                "{\"a\":1} trailing",
                "@");
        for (String bad : badInputs) {
            JsonParseOutcome outcome = JsonCodec.parse(bad);
            assertInstanceOf(JsonParseOutcome.Invalid.class, outcome, "Expected invalid for: " + bad);
        }
    }

    @Test
    void rejectsExcessiveNestingDepthCleanly() {
        String deep = "[".repeat(70) + "]".repeat(70);
        JsonParseOutcome outcome = JsonCodec.parse(deep);
        JsonParseOutcome.Invalid invalid = assertInstanceOf(JsonParseOutcome.Invalid.class, outcome);
        assertTrue(invalid.message().contains("depth"));
    }

    @Test
    void convertsJavaValuesAndRedactsSecrets() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("str", "hello");
        map.put("bool", true);
        map.put("int", 7);
        map.put("long", 9999999999L);
        map.put("double", 1.5);
        map.put("list", List.of("x", 2));
        map.put("secret", new Secret<>("top-secret-value"));
        map.put("decimal", new BigDecimal("12.34"));

        JsonValue.JsonObject encoded = assertInstanceOf(JsonValue.JsonObject.class, JsonCodec.fromJavaValue(map));
        assertEquals("[REDACTED]", encoded.string("secret").orElseThrow());
        assertTrue(!JsonCodec.stringify(encoded).contains("top-secret-value"));

        @SuppressWarnings("unchecked")
        Map<String, Object> decoded = (Map<String, Object>) JsonCodec.toJavaValue(encoded);
        assertEquals("hello", decoded.get("str"));
        assertEquals(true, decoded.get("bool"));
        assertEquals(7, decoded.get("int"));
        assertEquals(9999999999L, decoded.get("long"));
        assertEquals(1.5, decoded.get("double"));
        assertEquals(List.of("x", 2), decoded.get("list"));
        assertEquals("[REDACTED]", decoded.get("secret"));
    }

    @Test
    void rejectsNonFiniteNumbers() {
        assertThrows(IllegalArgumentException.class, () -> JsonValue.JsonNumber.of(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> JsonValue.JsonNumber.of(Double.POSITIVE_INFINITY));
    }

    @Test
    void typedAccessorsReturnEmptyForMismatchedTypes() {
        JsonParseOutcome.Parsed parsed = assertInstanceOf(
                JsonParseOutcome.Parsed.class,
                JsonCodec.parse("{\"s\":\"hi\",\"n\":1.5,\"b\":true,\"o\":{},\"a\":[]}"));
        JsonValue.JsonObject obj = assertInstanceOf(JsonValue.JsonObject.class, parsed.value());
        assertTrue(obj.intValue("n").isEmpty());
        assertTrue(obj.intValue("s").isEmpty());
        assertTrue(obj.string("b").isEmpty());
        assertTrue(obj.booleanValue("s").isEmpty());
        assertTrue(obj.object("a").isEmpty());
        assertTrue(obj.array("o").isEmpty());
    }
}
