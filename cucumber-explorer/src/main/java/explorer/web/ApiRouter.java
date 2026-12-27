package explorer.web;

import explorer.core.catalog.Catalog;
import explorer.core.diagnostics.DiagnosticSnapshot;
import explorer.core.json.JsonCodec;
import explorer.core.json.JsonValue;
import explorer.core.run.BaselineOutcome;
import explorer.core.run.RunEvent;
import explorer.core.run.RunSubmission;
import explorer.core.wire.ApiPayloads;
import explorer.core.wire.RouterConfig;
import explorer.shell.CatalogLoader;
import explorer.shell.ExplorerRuntime;
import explorer.shell.FlightRecorder;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Humble Driving Adapter routing HTTP requests to {@link ExplorerRuntime}, {@link CatalogLoader},
 * {@link FlightRecorder}, and {@link StaticAssets}.
 */
public final class ApiRouter {

    private static final String RUNS_PREFIX = "/api/runs/";
    private static final String CANCEL_SUFFIX = "/cancel";

    private final CatalogLoader catalogLoader;
    private final ExplorerRuntime runtime;
    private final RouterConfig config;
    private final FlightRecorder flightRecorder;
    private final StaticAssets staticAssets;

    public ApiRouter(
            CatalogLoader catalogLoader,
            ExplorerRuntime runtime,
            RouterConfig config,
            FlightRecorder flightRecorder,
            StaticAssets staticAssets) {
        this.catalogLoader = Objects.requireNonNull(catalogLoader, "catalogLoader");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.config = Objects.requireNonNull(config, "config");
        this.flightRecorder = Objects.requireNonNull(flightRecorder, "flightRecorder");
        this.staticAssets = Objects.requireNonNull(staticAssets, "staticAssets");
    }

    public sealed interface RouteOutcome
            permits RouteOutcome.JsonResponse, RouteOutcome.BinaryResponse, RouteOutcome.SseRun {

        record JsonResponse(int status, String body) implements RouteOutcome {}

        final class BinaryResponse implements RouteOutcome {
            private final int status;
            private final String contentType;
            private final byte[] body;

            public BinaryResponse(int status, String contentType, byte[] body) {
                this.status = status;
                this.contentType = Objects.requireNonNull(contentType, "contentType");
                this.body = Objects.requireNonNull(body, "body").clone();
            }

            public int status() {
                return status;
            }

            public String contentType() {
                return contentType;
            }

            public byte[] body() {
                return body.clone();
            }
        }

        final class SseRun implements RouteOutcome {
            private final String runId;
            private final BlockingQueue<RunEvent> events;

            SseRun(String runId, BlockingQueue<RunEvent> events) {
                this.runId = Objects.requireNonNull(runId, "runId");
                this.events = Objects.requireNonNull(events, "events");
            }

            public String runId() {
                return runId;
            }

            public Optional<RunEvent> pollEvent(long timeoutMs) throws InterruptedException {
                return Optional.ofNullable(events.poll(timeoutMs, TimeUnit.MILLISECONDS));
            }
        }
    }

    public RouteOutcome route(String method, String path, String hostHeader, String originHeader, String body) {
        if (!config.securityPolicy().isAllowedHostHeader(hostHeader)) {
            flightRecorder.record("http", "Rejected invalid Host header", "403");
            return json(403, ApiPayloads.errorJson("Forbidden: invalid Host header"));
        }
        if (!config.securityPolicy().isAllowedOriginHeader(method, originHeader)) {
            flightRecorder.record("http", "Rejected invalid Origin header", "403");
            return json(403, ApiPayloads.errorJson("Forbidden: invalid Origin header"));
        }
        return dispatch(method, path, body);
    }

    public boolean cancelRun(String runId) {
        return runtime.cancel(runId);
    }

    public void recordHttpError(String summary, String error) {
        flightRecorder.record("http", summary, error);
    }

    private RouteOutcome dispatch(String method, String path, String body) {
        if ("GET".equals(method)) {
            return dispatchGet(path);
        }
        if ("POST".equals(method)) {
            return dispatchPost(path, body);
        }
        return methodNotAllowed();
    }

    private RouteOutcome dispatchGet(String path) {
        return switch (path) {
            case "/health" -> json(200, ApiPayloads.healthJson());
            case "/api/version" ->
                json(
                        200,
                        ApiPayloads.versionJson(
                                config.runtimeInfo().provenance(),
                                config.runtimeInfo().javaVersion(),
                                config.runtimeInfo().osName()));
            case "/api/catalog" -> handleCatalog();
            case "/api/diagnostics" -> handleDiagnostics();
            default -> path.startsWith("/api/") ? notFound(path) : handleStaticAsset(path);
        };
    }

    private RouteOutcome dispatchPost(String path, String body) {
        if ("/api/preview".equals(path)) {
            return handlePreview(body);
        }
        if ("/api/runs".equals(path)) {
            return handleStartRun(body);
        }
        if ("/api/baseline".equals(path)) {
            return handleBaseline(body);
        }
        if (path.startsWith(RUNS_PREFIX) && path.endsWith(CANCEL_SUFFIX)) {
            return handleCancelRun(path);
        }
        if ("/health".equals(path) || path.startsWith("/api/version") || "/api/catalog".equals(path)) {
            return methodNotAllowed();
        }
        return notFound(path);
    }

    private RouteOutcome handleCatalog() {
        Catalog catalog = catalogLoader.loadCatalog();
        return json(
                200,
                ApiPayloads.catalogJson(catalog, config.profileCatalog().profiles(), config.baselineSupported()));
    }

    private RouteOutcome handleDiagnostics() {
        DiagnosticSnapshot snapshot = flightRecorder.snapshot(
                config.runtimeInfo().provenance(),
                config.runtimeInfo().javaVersion(),
                config.runtimeInfo().osName(),
                runtime.activeRunCount(),
                config.runtimeConfig().maxConcurrentRuns());
        return json(200, ApiPayloads.diagnosticsJson(snapshot));
    }

    private RouteOutcome handlePreview(String body) {
        Catalog catalog = catalogLoader.loadCatalog();
        ApiPayloads.PreviewOutcome outcome = ApiPayloads.evaluatePreview(
                body,
                catalog,
                config.runtimeConfig().resolvers(),
                config.runtimeConfig().validators());
        if (outcome instanceof ApiPayloads.PreviewOutcome.Ready ready) {
            return json(200, ready.body());
        }
        ApiPayloads.PreviewOutcome.Rejected rejected = (ApiPayloads.PreviewOutcome.Rejected) outcome;
        return json(400, ApiPayloads.errorJson(rejected.error()));
    }

    private RouteOutcome handleStartRun(String body) {
        Catalog catalog = catalogLoader.loadCatalog();
        ApiPayloads.RunParseOutcome parsed = ApiPayloads.parseRunRequest(body, catalog);
        if (parsed instanceof ApiPayloads.RunParseOutcome.Invalid invalid) {
            return json(400, ApiPayloads.errorJson(invalid.error()));
        }
        ApiPayloads.RunParseOutcome.Parsed req = (ApiPayloads.RunParseOutcome.Parsed) parsed;
        BlockingQueue<RunEvent> queue = new LinkedBlockingQueue<>();
        RunSubmission submission = runtime.startRun(req.request(), queue::add);
        if (submission instanceof RunSubmission.Rejected rejected) {
            int status = ApiPayloads.runRejectionStatus(rejected.rejection());
            return json(status, ApiPayloads.runRejectionJson(rejected.rejection()));
        }
        RunSubmission.Accepted accepted = (RunSubmission.Accepted) submission;
        return new RouteOutcome.SseRun(accepted.runId(), queue);
    }

    private RouteOutcome handleCancelRun(String path) {
        int end = path.length() - CANCEL_SUFFIX.length();
        String runId = path.substring(RUNS_PREFIX.length(), end);
        if (runId.isBlank() || runId.contains("/")) {
            return json(404, ApiPayloads.errorJson("Invalid runId"));
        }
        boolean cancelled = runtime.cancel(runId);
        return json(cancelled ? 200 : 404, ApiPayloads.cancelJson(runId, cancelled));
    }

    private RouteOutcome handleBaseline(String body) {
        if (!config.baselineSupported()) {
            return json(404, ApiPayloads.errorJson("Baseline callback is not configured"));
        }
        ApiPayloads.BaselineParseOutcome parsed = ApiPayloads.parseBaselineRequest(body);
        if (parsed instanceof ApiPayloads.BaselineParseOutcome.Invalid invalid) {
            return json(400, ApiPayloads.errorJson(invalid.error()));
        }
        ApiPayloads.BaselineParseOutcome.Parsed req = (ApiPayloads.BaselineParseOutcome.Parsed) parsed;
        Optional<BaselineOutcome> outcomeOpt = runtime.runBaseline(req.paramValues());
        if (outcomeOpt.isEmpty()) {
            return json(404, ApiPayloads.errorJson("Baseline callback is not configured"));
        }
        BaselineOutcome outcome = outcomeOpt.get();
        flightRecorder.record("baseline", "On-demand baseline reset " + outcome.status(), outcome.error());
        return json(200, ApiPayloads.baselineOutcomeJson(outcome));
    }

    private RouteOutcome handleStaticAsset(String path) {
        StaticAssets.AssetOutcome asset = staticAssets.load(path);
        return switch (asset) {
            case StaticAssets.AssetOutcome.Found found ->
                new RouteOutcome.BinaryResponse(200, found.contentType(), found.bytes());
            case StaticAssets.AssetOutcome.Forbidden forbidden ->
                json(403, ApiPayloads.errorJson(forbidden.reason()));
            case StaticAssets.AssetOutcome.NotFound notFound ->
                json(404, ApiPayloads.errorJson("Asset not found: " + notFound.path()));
        };
    }

    private static RouteOutcome.JsonResponse notFound(String path) {
        return json(404, ApiPayloads.errorJson("Not found: " + path));
    }

    private static RouteOutcome.JsonResponse methodNotAllowed() {
        return json(405, ApiPayloads.errorJson("Method not allowed"));
    }

    private static RouteOutcome.JsonResponse json(int status, JsonValue value) {
        return new RouteOutcome.JsonResponse(status, JsonCodec.stringify(value));
    }
}
