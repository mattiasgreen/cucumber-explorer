package explorer.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.api.BaselineCallback;
import explorer.api.Profile;
import explorer.api.RunParameter;
import explorer.core.catalog.FeatureText;
import explorer.core.common.BuildProvenance;
import explorer.core.json.JsonCodec;
import explorer.core.json.JsonParseOutcome;
import explorer.core.json.JsonValue;
import explorer.core.run.RunEvent;
import explorer.core.run.RunExecutionOutcome;
import explorer.core.run.RuntimeConfig;
import explorer.core.wire.HttpSecurityPolicy;
import explorer.core.wire.ProfileCatalog;
import explorer.core.wire.RouterConfig;
import explorer.core.wire.RuntimeInfo;
import explorer.platform.NoOpTelemetry;
import explorer.shell.CatalogLoader;
import explorer.shell.ExplorerRuntime;
import explorer.shell.FlightRecorder;
import explorer.shell.FlightRecordingTelemetry;
import explorer.shell.ports.ClockPort;
import explorer.shell.ports.CucumberRunnerPort;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * Level 2 behavioral tests for {@link ApiRouter} using in-memory fakes (no sockets).
 */
class ApiRouterTest {

    private static final Instant T0 = Instant.parse("2026-04-01T12:00:00Z");

    private static final String FEATURE =
            """
            Feature: Demo
              Scenario: Two steps
                Given step one
                Then step two
            """;

    private ApiRouter createRouter(CucumberRunnerPort runner, int maxConcurrentRuns) {
        return createRouter(runner, maxConcurrentRuns, java.util.Optional.empty());
    }

    private ApiRouter createRouter(
            CucumberRunnerPort runner, int maxConcurrentRuns, java.util.Optional<BaselineCallback> baselineCallback) {
        ClockPort clock = () -> T0;
        FlightRecorder recorder = new FlightRecorder(clock);
        CatalogLoader loader = new CatalogLoader(() -> List.of(new FeatureText("classpath:demo.feature", FEATURE)));
        RuntimeConfig config = new RuntimeConfig(
                List.of("explorer.glue"),
                List.of(
                        slice -> List.of(RunParameter.string("env").label("Env").required(true).build()),
                        RunParameter.secret("apiToken").global()),
                List.of(),
                maxConcurrentRuns,
                baselineCallback);
        ExplorerRuntime runtime = new ExplorerRuntime(
                loader, runner, clock, new FlightRecordingTelemetry(new NoOpTelemetry(), recorder), config);
        RouterConfig routerConfig = new RouterConfig(
                config,
                new ProfileCatalog(List.of(Profile.of("dev", "Dev", Map.of("env", "dev")))),
                new RuntimeInfo(new BuildProvenance("1.2.3", "deadbeef", "2026-04-01T00:00:00Z"), "21.0.2", "TestOS"),
                new HttpSecurityPolicy("127.0.0.1", List.of("explorer.internal")));
        return new ApiRouter(loader, runtime, routerConfig, recorder, new StaticAssets());
    }

    @Test
    void servesHealthVersionCatalogDiagnosticsPreviewAndStaticAssets() {
        ApiRouter router = createRouter((runId, slice, ctx, glue, sink) -> RunExecutionOutcome.passedOutcome(), 2);

        ApiRouter.RouteOutcome.JsonResponse health = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                router.route("GET", "/health", "127.0.0.1:8090", "", ""));
        assertEquals(200, health.status());
        assertEquals("{\"status\":\"UP\"}", health.body());

        ApiRouter.RouteOutcome.JsonResponse version = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                router.route("GET", "/api/version", "127.0.0.1:8090", "", ""));
        assertEquals(200, version.status());
        assertTrue(version.body().contains("\"gitSha\":\"deadbeef\""));

        ApiRouter.RouteOutcome.JsonResponse catalog = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                router.route("GET", "/api/catalog", "127.0.0.1:8090", "", ""));
        assertEquals(200, catalog.status());
        assertTrue(catalog.body().contains("classpath:demo.feature"));
        assertTrue(catalog.body().contains("\"profiles\""));

        ApiRouter.RouteOutcome.JsonResponse preview = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                router.route(
                        "POST",
                        "/api/preview",
                        "127.0.0.1:8090",
                        "http://127.0.0.1:8090",
                        "{\"featureUri\":\"classpath:demo.feature\",\"scenarioIndex\":0,\"stopAtStep\":1,\"paramValues\":{\"env\":\"qa\"}}"));
        assertEquals(200, preview.status());
        assertTrue(preview.body().contains("\"activeStepCount\":1"));

        ApiRouter.RouteOutcome.JsonResponse diag = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                router.route("GET", "/api/diagnostics", "127.0.0.1:8090", "", ""));
        assertEquals(200, diag.status());
        assertTrue(diag.body().contains("\"maxConcurrentRuns\":2"));

        ApiRouter.RouteOutcome.BinaryResponse index = assertInstanceOf(
                ApiRouter.RouteOutcome.BinaryResponse.class,
                router.route("GET", "/", "127.0.0.1:8090", "", ""));
        assertEquals(200, index.status());
        assertTrue(new String(index.body(), StandardCharsets.UTF_8).contains("Cucumber Explorer"));
    }

    @Test
    void enforcesHostOriginTraversalAndMethodGuards() {
        ApiRouter router = createRouter((runId, slice, ctx, glue, sink) -> RunExecutionOutcome.passedOutcome(), 2);

        assertEquals(
                403,
                assertInstanceOf(
                                ApiRouter.RouteOutcome.JsonResponse.class,
                                router.route("GET", "/health", "evil.example.com", "", ""))
                        .status());
        assertEquals(
                403,
                assertInstanceOf(
                                ApiRouter.RouteOutcome.JsonResponse.class,
                                router.route("POST", "/api/preview", "127.0.0.1:8090", "https://evil.example.com", "{}"))
                        .status());
        assertEquals(
                403,
                assertInstanceOf(
                                ApiRouter.RouteOutcome.JsonResponse.class,
                                router.route("GET", "/../secret.txt", "127.0.0.1:8090", "", ""))
                        .status());
        assertEquals(
                405,
                assertInstanceOf(
                                ApiRouter.RouteOutcome.JsonResponse.class,
                                router.route("POST", "/health", "127.0.0.1:8090", "", ""))
                        .status());
        assertEquals(
                404,
                assertInstanceOf(
                                ApiRouter.RouteOutcome.JsonResponse.class,
                                router.route("GET", "/api/unknown", "127.0.0.1:8090", "", ""))
                        .status());
    }

    @Test
    void validatesRunUpfrontReturns429WhenSaturatedAndCancelsActiveRun() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CucumberRunnerPort blockingRunner = (runId, slice, ctx, glue, sink) -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
                return RunExecutionOutcome.passedOutcome();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return RunExecutionOutcome.cancelledOutcome("Interrupted");
            }
        };
        ApiRouter router = createRouter(blockingRunner, 1);

        // Missing required param -> 400 with fieldErrors
        ApiRouter.RouteOutcome.JsonResponse invalid = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                router.route(
                        "POST",
                        "/api/runs",
                        "127.0.0.1:8090",
                        "",
                        "{\"featureUri\":\"classpath:demo.feature\",\"scenarioIndex\":0,\"stopAtStep\":1,\"paramValues\":{}}"));
        assertEquals(400, invalid.status());
        JsonParseOutcome.Parsed parsedErr = assertInstanceOf(JsonParseOutcome.Parsed.class, JsonCodec.parse(invalid.body()));
        JsonValue.JsonObject errObj = assertInstanceOf(JsonValue.JsonObject.class, parsedErr.value());
        assertTrue(errObj.object("fieldErrors").orElseThrow().get("env").isPresent());

        // Start valid run -> SseRun
        String validBody =
                "{\"featureUri\":\"classpath:demo.feature\",\"scenarioIndex\":0,\"stopAtStep\":1,\"paramValues\":{\"env\":\"qa\"}}";
        ApiRouter.RouteOutcome.SseRun sseRun = assertInstanceOf(
                ApiRouter.RouteOutcome.SseRun.class,
                router.route("POST", "/api/runs", "127.0.0.1:8090", "", validBody));
        assertTrue(started.await(2, TimeUnit.SECONDS));

        // Second concurrent run -> 429 Saturated
        ApiRouter.RouteOutcome.JsonResponse saturated = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                router.route("POST", "/api/runs", "127.0.0.1:8090", "", validBody));
        assertEquals(429, saturated.status());

        // Cancel active run -> 200
        ApiRouter.RouteOutcome.JsonResponse cancelled = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                router.route("POST", "/api/runs/" + sseRun.runId() + "/cancel", "127.0.0.1:8090", "", ""));
        assertEquals(200, cancelled.status());

        // Drain terminal RunCancelled event
        boolean sawCancelled = false;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline && !sawCancelled) {
            RunEvent ev = sseRun.pollEvent(100).orElse(null);
            if (ev instanceof RunEvent.RunCancelled) {
                sawCancelled = true;
            }
        }
        assertTrue(sawCancelled, "Expected RunCancelled event after cancel");
        release.countDown();

        // Cancel unknown run -> 404
        ApiRouter.RouteOutcome.JsonResponse missingCancel = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                router.route("POST", "/api/runs/does-not-exist/cancel", "127.0.0.1:8090", "", ""));
        assertEquals(404, missingCancel.status());
        assertFalse(missingCancel.body().contains("\"cancelled\":true"));
    }

    @Test
    void projectsBaselineSupportedAndHandlesPostApiBaseline() {
        CucumberRunnerPort noop = (runId, slice, ctx, glue, sink) -> RunExecutionOutcome.passedOutcome();

        // Unconfigured -> catalog.baselineSupported=false, POST /api/baseline -> 404
        ApiRouter unconfigured = createRouter(noop, 2);
        ApiRouter.RouteOutcome.JsonResponse catFalse = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                unconfigured.route("GET", "/api/catalog", "127.0.0.1:8090", "", ""));
        assertTrue(catFalse.body().contains("\"baselineSupported\":false"));
        ApiRouter.RouteOutcome.JsonResponse notConfigured = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                unconfigured.route("POST", "/api/baseline", "127.0.0.1:8090", "", "{\"paramValues\":{}}"));
        assertEquals(404, notConfigured.status());

        // Configured -> catalog.baselineSupported=true, invalid JSON -> 400, valid -> 200
        ApiRouter configured = createRouter(
                noop,
                2,
                java.util.Optional.of(ctx -> {
                    ctx.log("Converging baseline for " + ctx.stringParam("customerId", "none"));
                    ctx.record("Baseline Summary", "Converged 2 records");
                }));
        ApiRouter.RouteOutcome.JsonResponse catTrue = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                configured.route("GET", "/api/catalog", "127.0.0.1:8090", "", ""));
        assertTrue(catTrue.body().contains("\"baselineSupported\":true"));

        ApiRouter.RouteOutcome.JsonResponse badReq = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                configured.route("POST", "/api/baseline", "127.0.0.1:8090", "", "{bad"));
        assertEquals(400, badReq.status());

        ApiRouter.RouteOutcome.JsonResponse okResp = assertInstanceOf(
                ApiRouter.RouteOutcome.JsonResponse.class,
                configured.route(
                        "POST",
                        "/api/baseline",
                        "127.0.0.1:8090",
                        "",
                        "{\"paramValues\":{\"customerId\":\"CUST-9\",\"apiToken\":\"secret-xyz\"}}"));
        assertEquals(200, okResp.status());
        assertTrue(okResp.body().contains("\"status\":\"SUCCEEDED\""));
        assertTrue(okResp.body().contains("Converged 2 records"));
        assertTrue(okResp.body().contains("Converging baseline for CUST-9"));
        assertFalse(okResp.body().contains("secret-xyz"));
    }
}
