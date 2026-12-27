package explorer.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.CucumberExplorer;
import explorer.RunningExplorer;
import explorer.api.Profile;
import explorer.api.RunParameter;
import explorer.platform.NoOpTelemetry;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Level 3 integration tests booting a real {@link CucumberExplorer} on an ephemeral port
 * and exercising HTTP, SSE streaming, cancel/disconnect, 400/403/413/429, and security headers.
 */
class ExplorerHttpServerTest {

    private static final String FEATURE_CONTENT =
            """
            Feature: Customer Onboarding
              Scenario: Create customer and log
                Given a customer "alice" is created
                When a child virtual thread logs for the customer
                Then the customer setup is complete
            """;

    @TempDir
    Path tempDir;

    @Test
    void fullHttpAndRealCucumberSseRunLifecycle() throws Exception {
        Path featureFile = tempDir.resolve("onboarding.feature");
        Files.writeString(featureFile, FEATURE_CONTENT, StandardCharsets.UTF_8);

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        try (RunningExplorer explorer = CucumberExplorer.builder()
                .features(tempDir.toString())
                .glue("explorer.platform.testglue")
                .parameter(RunParameter.string("env").label("Environment").required(true).build())
                .profile(Profile.of("qa", "QA", Map.of("env", "qa")))
                .port(0)
                .maxConcurrentRuns(2)
                .sseKeepalive(Duration.ofMillis(200))
                .telemetry(new NoOpTelemetry())
                .start()) {

            String base = explorer.baseUrl();
            assertTrue(explorer.port() > 0);

            // GET /health + security headers
            HttpResponse<String> health = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/health")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, health.statusCode());
            assertEquals("{\"status\":\"UP\"}", health.body());
            assertEquals("DENY", health.headers().firstValue("X-Frame-Options").orElse(""));
            assertEquals("nosniff", health.headers().firstValue("X-Content-Type-Options").orElse(""));
            assertTrue(health.headers()
                    .firstValue("Content-Security-Policy")
                    .orElse("")
                    .contains("default-src 'self'"));

            // GET / and /app.js
            HttpResponse<String> root = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, root.statusCode());
            assertTrue(root.body().contains("Cucumber Explorer"));

            HttpResponse<String> js = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/app.js")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, js.statusCode());
            assertTrue(js.body().contains("formatVersionBadge"));

            // GET /api/version
            HttpResponse<String> version = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/version")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, version.statusCode());
            assertTrue(version.body().contains("\"javaVersion\""));

            // GET /api/catalog
            HttpResponse<String> catalog = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/catalog")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, catalog.statusCode());
            assertTrue(catalog.body().contains("onboarding.feature"));
            assertTrue(catalog.body().contains("\"profiles\""));

            // POST /api/preview (1..1 slice)
            String previewReq =
                    """
                    {"featureUri":"onboarding.feature","scenarioIndex":0,"stopAtStep":1,"paramValues":{"env":"qa"}}
                    """;
            HttpResponse<String> preview = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/preview"))
                            .POST(HttpRequest.BodyPublishers.ofString(previewReq))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, preview.statusCode());
            assertTrue(preview.body().contains("\"activeStepCount\":1"));

            // POST /api/runs with missing required param -> 400 JSON (not SSE!)
            String invalidRunReq =
                    """
                    {"featureUri":"onboarding.feature","scenarioIndex":0,"stopAtStep":1,"paramValues":{}}
                    """;
            HttpResponse<String> badRun = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/runs"))
                            .POST(HttpRequest.BodyPublishers.ofString(invalidRunReq))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(400, badRun.statusCode());
            assertTrue(badRun.body().contains("fieldErrors"));

            // POST /api/runs -> real Cucumber execution over SSE
            String validRunReq =
                    """
                    {"featureUri":"onboarding.feature","scenarioIndex":0,"stopAtStep":2,"paramValues":{"env":"qa"}}
                    """;
            HttpResponse<String> sse = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/runs"))
                            .POST(HttpRequest.BodyPublishers.ofString(validRunReq))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, sse.statusCode());
            assertTrue(sse.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"));
            String streamBody = sse.body();
            assertTrue(streamBody.contains("event: run_started"), streamBody);
            assertTrue(streamBody.contains("event: step_started"), streamBody);
            assertTrue(streamBody.contains("event: step_finished"), streamBody);
            assertTrue(streamBody.contains("event: log_line"), streamBody);
            assertTrue(streamBody.contains("event: run_finished"), streamBody);
            assertTrue(streamBody.contains("alice-qa"), streamBody);

            // GET /api/diagnostics reflects recorded run
            HttpResponse<String> diag = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/diagnostics")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, diag.statusCode());
            assertTrue(diag.body().contains("onboarding.feature"));

            // POST /api/runs/unknown/cancel -> 404
            HttpResponse<String> cancelMissing = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/runs/unknown-id/cancel"))
                            .POST(HttpRequest.BodyPublishers.noBody())
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, cancelMissing.statusCode());
        }
    }

    @Test
    void enforcesHostOriginAndBodySizeLimitsOverRealSockets() throws Exception {
        Path featureFile = tempDir.resolve("onboarding.feature");
        Files.writeString(featureFile, FEATURE_CONTENT, StandardCharsets.UTF_8);

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        try (RunningExplorer explorer = CucumberExplorer.builder()
                .features(tempDir.toString())
                .glue("explorer.platform.testglue")
                .port(0)
                .telemetry(new NoOpTelemetry())
                .start()) {

            // Raw socket with unauthorized Host header -> 403
            String rawHostResponse = sendRawHttp(
                    explorer.port(),
                    "GET /health HTTP/1.1\r\nHost: evil.example.com\r\nConnection: close\r\n\r\n");
            assertTrue(rawHostResponse.startsWith("HTTP/1.1 403"), rawHostResponse);

            // Raw socket with unauthorized Origin on POST -> 403
            String rawOriginResponse = sendRawHttp(
                    explorer.port(),
                    "POST /api/preview HTTP/1.1\r\nHost: 127.0.0.1:"
                            + explorer.port()
                            + "\r\nOrigin: https://evil.example.com\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}");
            assertTrue(rawOriginResponse.startsWith("HTTP/1.1 403"), rawOriginResponse);

            // Raw socket path traversal -> 403
            String rawTraversal = sendRawHttp(
                    explorer.port(),
                    "GET /%2e%2e/secret.txt HTTP/1.1\r\nHost: 127.0.0.1:"
                            + explorer.port()
                            + "\r\nConnection: close\r\n\r\n");
            assertTrue(rawTraversal.startsWith("HTTP/1.1 403"), rawTraversal);

            // Oversized request body (> 1 MiB) -> 413
            String oversized = "\"" + "x".repeat(ExplorerHttpServer.MAX_REQUEST_BODY_BYTES + 128) + "\"";
            HttpResponse<String> tooLarge = client.send(
                    HttpRequest.newBuilder(URI.create(explorer.baseUrl() + "/api/preview"))
                            .POST(HttpRequest.BodyPublishers.ofString(oversized))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(413, tooLarge.statusCode());
        }
    }

    @Test
    void streamsKeepaliveAndSupportsCancelAnd429Saturation() throws Exception {
        Path featureFile = tempDir.resolve("slow.feature");
        Files.writeString(
                featureFile,
                """
                Feature: Slow
                  Scenario: Wait for cancel
                    Given a slow explorer step waits for interruption
                """,
                StandardCharsets.UTF_8);

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        try (RunningExplorer explorer = CucumberExplorer.builder()
                .features(tempDir.toString())
                .glue("explorer.web")
                .port(0)
                .maxConcurrentRuns(1)
                .sseKeepalive(Duration.ofMillis(100))
                .telemetry(new NoOpTelemetry())
                .start()) {

            String runReq = "{\"featureUri\":\"slow.feature\",\"scenarioIndex\":0,\"stopAtStep\":1}";
            CompletableFuture<HttpResponse<InputStream>> streamFuture = client.sendAsync(
                    HttpRequest.newBuilder(URI.create(explorer.baseUrl() + "/api/runs"))
                            .POST(HttpRequest.BodyPublishers.ofString(runReq))
                            .build(),
                    HttpResponse.BodyHandlers.ofInputStream());

            HttpResponse<InputStream> sseResp = streamFuture.get(5, TimeUnit.SECONDS);
            assertEquals(200, sseResp.statusCode());

            String runId = "";
            boolean sawKeepalive = false;
            try (BufferedReader reader =
                    new BufferedReader(new InputStreamReader(sseResp.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("data: ") && line.contains("\"runId\":\"") && runId.isEmpty()) {
                        int start = line.indexOf("\"runId\":\"") + "\"runId\":\"".length();
                        int end = line.indexOf('"', start);
                        runId = line.substring(start, end);

                        // While active, a second run must be rejected with 429
                        HttpResponse<String> second = client.send(
                                HttpRequest.newBuilder(URI.create(explorer.baseUrl() + "/api/runs"))
                                        .POST(HttpRequest.BodyPublishers.ofString(runReq))
                                        .build(),
                                HttpResponse.BodyHandlers.ofString());
                        assertEquals(429, second.statusCode());
                    }
                    if (line.startsWith(": keepalive") && !sawKeepalive && !runId.isEmpty()) {
                        sawKeepalive = true;
                        HttpResponse<String> cancel = client.send(
                                HttpRequest.newBuilder(URI.create(explorer.baseUrl() + "/api/runs/" + runId + "/cancel"))
                                        .POST(HttpRequest.BodyPublishers.noBody())
                                        .build(),
                                HttpResponse.BodyHandlers.ofString());
                        assertEquals(200, cancel.statusCode());
                    }
                    if (line.equals("event: run_cancelled")) {
                        break;
                    }
                }
            }
            assertFalse(runId.isEmpty(), "Expected runId from run_started event");
            assertTrue(sawKeepalive, "Expected at least one SSE keepalive comment");
        }
    }

    @Test
    void servesBaselineEndpointOverRealHttpWhenConfigured() throws Exception {
        Path featureFile = tempDir.resolve("onboarding.feature");
        Files.writeString(featureFile, FEATURE_CONTENT, StandardCharsets.UTF_8);

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        try (RunningExplorer explorer = CucumberExplorer.builder()
                .features(tempDir.toString())
                .glue("explorer.platform.testglue")
                .parameter(RunParameter.secret("apiToken").build())
                .baselineCallback(ctx -> {
                    String cust = ctx.stringParam("customerId", "unknown");
                    ctx.log("HTTP baseline reset for " + cust);
                    ctx.record("Baseline Summary", "Converged records for " + cust);
                })
                .port(0)
                .telemetry(new NoOpTelemetry())
                .start()) {

            HttpResponse<String> catalog = client.send(
                    HttpRequest.newBuilder(URI.create(explorer.baseUrl() + "/api/catalog")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, catalog.statusCode());
            assertTrue(catalog.body().contains("\"baselineSupported\":true"));

            HttpResponse<String> baseline = client.send(
                    HttpRequest.newBuilder(URI.create(explorer.baseUrl() + "/api/baseline"))
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    "{\"paramValues\":{\"customerId\":\"CUST-HTTP-1\",\"apiToken\":\"raw-secret\"}}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, baseline.statusCode());
            assertTrue(baseline.body().contains("\"status\":\"SUCCEEDED\""));
            assertTrue(baseline.body().contains("Converged records for CUST-HTTP-1"));
            assertFalse(baseline.body().contains("raw-secret"));
        }
    }

    private static String sendRawHttp(int port, String rawRequest) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(3000);
            socket.getOutputStream().write(rawRequest.getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
