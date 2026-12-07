package explorer.core.wire;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure Host and Origin validation policy defending against DNS rebinding and cross-site requests.
 */
public final class HttpSecurityPolicy {

    private final Set<String> allowedHostNames;

    public HttpSecurityPolicy(String bindHost, List<String> extraAllowedHosts) {
        Objects.requireNonNull(bindHost, "bindHost");
        Objects.requireNonNull(extraAllowedHosts, "extraAllowedHosts");
        Set<String> allowed = new LinkedHashSet<>();
        allowed.add("localhost");
        allowed.add("127.0.0.1");
        allowed.add("[::1]");
        String normalizedBind = normalizeHostName(bindHost);
        if (!normalizedBind.isEmpty() && !"0.0.0.0".equals(normalizedBind) && !"::".equals(normalizedBind)) {
            allowed.add(normalizedBind);
        }
        for (String host : extraAllowedHosts) {
            String normalized = normalizeHostName(host);
            if (!normalized.isEmpty()) {
                allowed.add(normalized);
            }
        }
        this.allowedHostNames = Collections.unmodifiableSet(allowed);
    }

    public boolean isAllowedHostHeader(String hostHeader) {
        if (hostHeader == null || hostHeader.isBlank()) {
            return false;
        }
        Optional<String> host = extractHostFromAuthority(hostHeader.trim());
        return host.isPresent() && allowedHostNames.contains(host.get());
    }

    public boolean isAllowedOriginHeader(String method, String originHeader) {
        Objects.requireNonNull(method, "method");
        if (!isMutatingMethod(method)) {
            return true;
        }
        if (originHeader == null || originHeader.isBlank()) {
            return true;
        }
        String trimmed = originHeader.trim();
        if ("null".equalsIgnoreCase(trimmed)) {
            return false;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        String remainder;
        if (lower.startsWith("http://")) {
            remainder = trimmed.substring("http://".length());
        } else if (lower.startsWith("https://")) {
            remainder = trimmed.substring("https://".length());
        } else {
            return false;
        }
        if (remainder.contains("/") || remainder.contains("?") || remainder.contains("#") || remainder.contains("@")) {
            return false;
        }
        Optional<String> host = extractHostFromAuthority(remainder);
        return host.isPresent() && allowedHostNames.contains(host.get());
    }

    public static boolean isMutatingMethod(String method) {
        String upper = method.toUpperCase(Locale.ROOT);
        return "POST".equals(upper)
                || "PUT".equals(upper)
                || "PATCH".equals(upper)
                || "DELETE".equals(upper);
    }

    private static String normalizeHostName(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            return "";
        }
        return extractHostFromAuthority(trimmed).orElse("");
    }

    private static Optional<String> extractHostFromAuthority(String authority) {
        if (authority.isEmpty() || authority.contains(" ") || authority.contains("\t")) {
            return Optional.empty();
        }
        if (authority.startsWith("[")) {
            return extractIpv6Host(authority);
        }
        return extractIpv4OrDomainHost(authority);
    }

    private static Optional<String> extractIpv6Host(String authority) {
        int close = authority.indexOf(']');
        if (close < 0) {
            return Optional.empty();
        }
        String ipv6 = authority.substring(0, close + 1).toLowerCase(Locale.ROOT);
        String tail = authority.substring(close + 1);
        return (tail.isEmpty() || isValidPortSuffix(tail)) ? Optional.of(ipv6) : Optional.empty();
    }

    private static Optional<String> extractIpv4OrDomainHost(String authority) {
        int colon = authority.indexOf(':');
        if (colon < 0) {
            return Optional.of(authority.toLowerCase(Locale.ROOT));
        }
        if (authority.indexOf(':', colon + 1) >= 0) {
            return Optional.empty();
        }
        String host = authority.substring(0, colon).toLowerCase(Locale.ROOT);
        String tail = authority.substring(colon);
        return (!host.isEmpty() && isValidPortSuffix(tail)) ? Optional.of(host) : Optional.empty();
    }

    private static boolean isValidPortSuffix(String tail) {
        if (!tail.startsWith(":") || tail.length() < 2) {
            return false;
        }
        for (int i = 1; i < tail.length(); i++) {
            char c = tail.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        try {
            int port = Integer.parseInt(tail.substring(1));
            return port >= 1 && port <= 65535;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }
}
