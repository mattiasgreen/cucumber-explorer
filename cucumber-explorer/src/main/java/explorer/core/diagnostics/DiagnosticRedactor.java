package explorer.core.diagnostics;

import explorer.api.Secret;
import explorer.core.telemetry.TelemetrySanitizer;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Pure redaction utilities scrubbing sensitive credentials, auth headers, query credentials,
 * home-directory paths/usernames, and IPv4 addresses before recording diagnostic entries.
 */
public final class DiagnosticRedactor {

    private static final String REDACTED = "[REDACTED]";

    private static final Pattern AUTH_HEADER_PATTERN = Pattern.compile(
            "(?i)(authorization\\s*[:=]\\s*(?:bearer|basic)\\s+)[^\\s,;\"']+|(?i)\\b((?:bearer|basic)\\s+)[A-Za-z0-9._~+/=-]{6,}");

    private static final Pattern QUERY_PARAM_PATTERN = Pattern.compile(
            "(?i)([?&](?:access_token|api_key|apikey|token|password|passwd|secret|auth|key)=)[^&\\s\"']+");

    private static final Pattern CREDENTIAL_KV_PATTERN = Pattern.compile(
            "(?i)(\\b(?:password|passwd|apikey|api_key|secret|token|authorization)\\s*[:=]\\s*\"?)[^\\s,;\"'&]+");

    private static final Pattern UNIX_HOME_PATTERN = Pattern.compile("(?:/Users/|/home/)[^/\\s\"':;]+");

    private static final Pattern WIN_HOME_PATTERN = Pattern.compile("(?i)[A-Z]:[\\\\/]Users[\\\\/][^\\\\/\\s\"':;]+");

    private static final Pattern IPV4_PATTERN =
            Pattern.compile("\\b(?:(?:25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}(?:25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\b");

    private DiagnosticRedactor() {}

    public static String redactObject(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Secret<?>) {
            return REDACTED;
        }
        return redact(value.toString());
    }

    public static String redact(String raw) {
        Objects.requireNonNull(raw, "raw");
        if (raw.isEmpty()) {
            return "";
        }
        String sanitized = TelemetrySanitizer.sanitize(raw);
        sanitized = AUTH_HEADER_PATTERN.matcher(sanitized).replaceAll(match -> {
            String g1 = match.group(1);
            String prefix = g1 != null ? g1 : Objects.requireNonNullElse(match.group(2), "");
            return prefix + REDACTED;
        });
        sanitized = QUERY_PARAM_PATTERN.matcher(sanitized).replaceAll("$1" + REDACTED);
        sanitized = CREDENTIAL_KV_PATTERN.matcher(sanitized).replaceAll("$1" + REDACTED);
        sanitized = WIN_HOME_PATTERN.matcher(sanitized).replaceAll("<HOME>");
        sanitized = UNIX_HOME_PATTERN.matcher(sanitized).replaceAll("<HOME>");
        sanitized = IPV4_PATTERN.matcher(sanitized).replaceAll("<IP>");
        return sanitized;
    }
}
