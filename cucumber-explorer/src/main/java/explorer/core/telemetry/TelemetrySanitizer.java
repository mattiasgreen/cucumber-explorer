package explorer.core.telemetry;

import java.util.Objects;

/**
 * Pure CRLF sanitizer preventing log/telemetry injection across structured events and metrics.
 */
public final class TelemetrySanitizer {

    private TelemetrySanitizer() {}

    public static String sanitize(String input) {
        Objects.requireNonNull(input, "input");
        if (input.indexOf('\r') < 0 && input.indexOf('\n') < 0) {
            return input;
        }
        return input.replace('\r', ' ').replace('\n', ' ');
    }
}
