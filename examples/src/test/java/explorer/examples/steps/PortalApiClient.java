package explorer.examples.steps;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Thin HTTP client used by untouched step definitions to call the in-process API server,
 * propagating correlation IDs and selective mocking headers strictly inside {@code examples/}.
 */
public final class PortalApiClient {

    private static final Logger LOG = LoggerFactory.getLogger(PortalApiClient.class);
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private PortalApiClient() {}

    public static HttpResponse<String> get(TestDataContext ctx, String pathAndQuery) {
        HttpRequest request = baseBuilder(ctx, pathAndQuery).GET().build();
        return send(request, ctx);
    }

    public static HttpResponse<String> postForm(TestDataContext ctx, String path, Map<String, String> form) {
        String encoded = form.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));
        HttpRequest request = baseBuilder(ctx, path)
                .header("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(encoded, StandardCharsets.UTF_8))
                .build();
        return send(request, ctx);
    }

    public static HttpResponse<String> delete(TestDataContext ctx, String path) {
        HttpRequest request = baseBuilder(ctx, path).DELETE().build();
        return send(request, ctx);
    }

    public static String extractJsonString(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(field) + "\":\"([^\"]*)\"").matcher(json);
        if (!matcher.find()) {
            throw new IllegalStateException("Field '" + field + "' not found in response: " + json);
        }
        return matcher.group(1);
    }

    public static int extractJsonInt(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(field) + "\":(\\d+)").matcher(json);
        if (!matcher.find()) {
            throw new IllegalStateException("Numeric field '" + field + "' not found in response: " + json);
        }
        return Integer.parseInt(matcher.group(1));
    }

    public static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static HttpRequest.Builder baseBuilder(TestDataContext ctx, String path) {
        String mockHeader = "mocked".equalsIgnoreCase(ctx.mode()) ? String.join(",", ctx.mockServices()) : "";
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(PortalRuntime.baseUrl() + path))
                .timeout(Duration.ofSeconds(5))
                .header("X-Environment", ctx.environment())
                .header("X-Execution-Mode", ctx.mode())
                .header("X-Mock-Services", mockHeader)
                .header("X-Correlation-Id", ctx.correlationId());
        if (ctx.apiToken() != null && !ctx.apiToken().isBlank()) {
            builder.header("Authorization", "Bearer " + ctx.apiToken());
        }
        return builder;
    }

    private static HttpResponse<String> send(HttpRequest request, TestDataContext ctx) {
        try {
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            LOG.info(
                    "{} {} -> {} [env={}, mode={}, corr={}]",
                    request.method(),
                    request.uri().getRawPath(),
                    response.statusCode(),
                    ctx.environment(),
                    ctx.mode(),
                    ctx.correlationId());
            return response;
        } catch (IOException ex) {
            throw new UncheckedIOException("HTTP call failed: " + request.uri(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("HTTP call interrupted: " + request.uri(), ex);
        }
    }
}
