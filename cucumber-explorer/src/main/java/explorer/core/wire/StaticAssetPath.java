package explorer.core.wire;

import java.util.Locale;
import java.util.Objects;

/**
 * Pure static-asset path normalizer and path-traversal guard for {@code /explorer/web/} resources.
 */
public sealed interface StaticAssetPath permits StaticAssetPath.Resolved, StaticAssetPath.Forbidden {

    record Resolved(String resourcePath, String contentType) implements StaticAssetPath {
        public Resolved {
            Objects.requireNonNull(resourcePath, "resourcePath");
            Objects.requireNonNull(contentType, "contentType");
        }
    }

    record Forbidden(String reason) implements StaticAssetPath {
        public Forbidden {
            Objects.requireNonNull(reason, "reason");
        }
    }

    static StaticAssetPath resolve(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return new Resolved("index.html", "text/html; charset=utf-8");
        }
        if (isSuspiciousPath(rawPath)) {
            return new Forbidden("Rejected suspicious static asset path");
        }
        String stripped = rawPath.startsWith("/") ? rawPath.substring(1) : rawPath;
        if (stripped.isEmpty()) {
            return new Resolved("index.html", "text/html; charset=utf-8");
        }
        return new Resolved(stripped, contentTypeFor(stripped));
    }

    private static boolean isSuspiciousPath(String rawPath) {
        if (rawPath.contains("..") || rawPath.contains("\\") || rawPath.indexOf('\0') >= 0 || rawPath.contains("//")) {
            return true;
        }
        String lower = rawPath.toLowerCase(Locale.ROOT);
        return lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c");
    }

    static String contentTypeFor(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            return "text/html; charset=utf-8";
        }
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) {
            return "text/javascript; charset=utf-8";
        }
        if (lower.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (lower.endsWith(".svg")) {
            return "image/svg+xml";
        }
        if (lower.endsWith(".json")) {
            return "application/json; charset=utf-8";
        }
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".ico")) {
            return "image/x-icon";
        }
        return "application/octet-stream";
    }
}
