package explorer.core.telemetry;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable W3C Trace Context ({@code traceparent}) value object.
 */
public record TraceContext(String traceId, String spanId, String traceFlags) {

    private static final int TRACE_ID_LEN = 32;
    private static final int SPAN_ID_LEN = 16;
    private static final int FLAGS_LEN = 2;
    private static final String DEFAULT_FLAGS = "01";

    public TraceContext {
        traceId = validateHex(traceId, TRACE_ID_LEN, "traceId");
        spanId = validateHex(spanId, SPAN_ID_LEN, "spanId");
        traceFlags = validateHex(traceFlags, FLAGS_LEN, "traceFlags");
    }

    public static TraceContext fromUuids(String traceUuid, String spanUuid) {
        Objects.requireNonNull(traceUuid, "traceUuid");
        Objects.requireNonNull(spanUuid, "spanUuid");
        String normalizedTrace = stripHyphens(traceUuid);
        String normalizedSpan = stripHyphens(spanUuid);
        if (normalizedSpan.length() > SPAN_ID_LEN) {
            normalizedSpan = normalizedSpan.substring(0, SPAN_ID_LEN);
        }
        return new TraceContext(normalizedTrace, normalizedSpan, DEFAULT_FLAGS);
    }

    public String toTraceparent() {
        return "00-" + traceId + "-" + spanId + "-" + traceFlags;
    }

    private static String stripHyphens(String raw) {
        return raw.replace("-", "").toLowerCase(Locale.ROOT);
    }

    private static String validateHex(String value, int expectedLength, String fieldName) {
        Objects.requireNonNull(value, fieldName);
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.length() != expectedLength) {
            throw new IllegalArgumentException(
                    fieldName + " must be " + expectedLength + " hex chars, got " + lower.length());
        }
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) {
                throw new IllegalArgumentException(fieldName + " must contain only hex characters");
            }
        }
        return lower;
    }
}
