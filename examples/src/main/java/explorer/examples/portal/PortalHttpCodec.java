package explorer.examples.portal;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Package-private HTTP request/response encoding helpers for {@link DummyPortalServer}.
 */
final class PortalHttpCodec {

    private PortalHttpCodec() {}

    static PortalStore.RequestMeta extractMeta(HttpExchange exchange) {
        return new PortalStore.RequestMeta(
                headerOrDefault(exchange, "X-Environment", "local"),
                headerOrDefault(exchange, "X-Execution-Mode", "mocked"),
                headerOrDefault(exchange, "X-Mock-Services", ""),
                headerOrDefault(exchange, "X-Correlation-Id", "none"));
    }

    static String headerOrDefault(HttpExchange exchange, String name, String fallback) {
        String value = exchange.getRequestHeaders().getFirst(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    static String readBody(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readAllBytes();
        return new String(bytes, StandardCharsets.UTF_8);
    }

    static Map<String, String> parseForm(String raw) {
        Map<String, String> params = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            return params;
        }
        for (String pair : raw.split("&", -1)) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String key = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String val = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                params.put(key, val);
            }
        }
        return params;
    }

    static List<PortalStore.ChildBinding> parseChildren(String encoded) {
        if (encoded.isBlank()) {
            return List.of();
        }
        List<PortalStore.ChildBinding> result = new ArrayList<>();
        for (String row : encoded.split(";", -1)) {
            String[] cols = row.split("\\|", -1);
            if (cols.length >= 4) {
                result.add(new PortalStore.ChildBinding(cols[0], cols[1], cols[2], cols[3]));
            }
        }
        return result;
    }

    static String loanJson(PortalStore.LoanRecord loan) {
        return "{\"id\":\""
                + escapeJson(loan.id())
                + "\",\"status\":\""
                + escapeJson(loan.status())
                + "\",\"amountSek\":"
                + loan.amountSek()
                + "}";
    }

    static String claimJson(PortalStore.ClaimRecord claim) {
        return "{\"id\":\""
                + escapeJson(claim.id())
                + "\",\"status\":\""
                + escapeJson(claim.status())
                + "\",\"payoutAmountSek\":"
                + claim.receiptAmountSek()
                + ",\"payoutCurrency\":\""
                + escapeJson(claim.payoutCurrency())
                + "\"}";
    }

    static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        sendResponse(exchange, status, "application/json; charset=utf-8", json);
    }

    static void sendHtml(HttpExchange exchange, int status, String html) throws IOException {
        sendResponse(exchange, status, "text/html; charset=utf-8", html);
    }

    static void sendResponse(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    static String escapeJson(String raw) {
        return raw.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }
}
