package explorer.web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import explorer.core.json.JsonCodec;
import explorer.core.run.RunEvent;
import explorer.core.wire.ApiPayloads;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Embedded JDK {@link HttpServer} over virtual threads serving {@link ApiRouter} HTTP and SSE endpoints.
 */
public final class ExplorerHttpServer implements AutoCloseable {

    public static final int MAX_REQUEST_BODY_BYTES = 1024 * 1024;
    public static final Duration DEFAULT_SSE_KEEPALIVE = Duration.ofSeconds(15);

    private static final String CSP_HEADER = "default-src 'self'; frame-ancestors 'none'";
    private static final SseStream[] EMPTY_STREAMS = new SseStream[0];

    private final ApiRouter router;
    private final String bindHost;
    private final int requestedPort;
    private final Duration sseKeepalive;
    private final AtomicReference<Optional<RunningState>> state;
    private final AtomicReference<SseStream[]> activeStreams;

    public ExplorerHttpServer(ApiRouter router, String bindHost, int requestedPort) {
        this(router, bindHost, requestedPort, DEFAULT_SSE_KEEPALIVE);
    }

    public ExplorerHttpServer(ApiRouter router, String bindHost, int requestedPort, Duration sseKeepalive) {
        this.router = Objects.requireNonNull(router, "router");
        this.bindHost = Objects.requireNonNull(bindHost, "bindHost");
        this.requestedPort = requestedPort;
        this.sseKeepalive = Objects.requireNonNull(sseKeepalive, "sseKeepalive");
        this.state = new AtomicReference<>(Optional.empty());
        this.activeStreams = new AtomicReference<>(EMPTY_STREAMS);
    }

    public synchronized int start() throws IOException {
        Optional<RunningState> existing = currentState();
        if (existing.isPresent()) {
            return existing.get().port();
        }
        HttpServer server = HttpServer.create(new InetSocketAddress(bindHost, requestedPort), 0);
        int actualPort = server.getAddress().getPort();
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/", this::handleExchange);
        server.start();
        state.set(Optional.of(new RunningState(server, executor, actualPort)));
        return actualPort;
    }

    public synchronized void stop() {
        Optional<RunningState> running = state.getAndSet(Optional.empty());
        closeAllStreams();
        if (running != null && running.isPresent()) {
            running.get().server().stop(0);
            running.get().executor().shutdownNow();
        }
    }

    @Override
    public void close() {
        stop();
    }

    public int port() {
        return currentState()
                .map(RunningState::port)
                .orElseThrow(() -> new IllegalStateException("ExplorerHttpServer is not started"));
    }

    public String baseUrl() {
        String displayHost = "0.0.0.0".equals(bindHost) ? "127.0.0.1" : bindHost;
        return "http://" + displayHost + ":" + port();
    }

    private Optional<RunningState> currentState() {
        return Objects.requireNonNull(state.get(), "state");
    }

    private void handleExchange(HttpExchange exchange) {
        try {
            dispatchExchange(exchange);
        } catch (IOException ignored) {
            // Client closed connection mid-response.
        } catch (RuntimeException ex) {
            router.recordHttpError("Unhandled server error", Objects.requireNonNullElse(ex.getMessage(), "error"));
            sendErrorBestEffort(exchange, 500, "Internal server error");
        } finally {
            exchange.close();
        }
    }

    private void dispatchExchange(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String rawPath = Objects.requireNonNullElse(exchange.getRequestURI().getRawPath(), "/");
        Headers headers = exchange.getRequestHeaders();
        String host = firstHeader(headers, "Host");
        String origin = firstHeader(headers, "Origin");

        Optional<String> bodyOpt = readRequestBody(exchange, headers);
        if (bodyOpt.isEmpty()) {
            sendJson(exchange, 413, JsonCodec.stringify(ApiPayloads.errorJson("Request body exceeds 1 MiB limit")));
            return;
        }

        ApiRouter.RouteOutcome outcome = router.route(method, rawPath, host, origin, bodyOpt.get());
        switch (outcome) {
            case ApiRouter.RouteOutcome.JsonResponse json -> sendJson(exchange, json.status(), json.body());
            case ApiRouter.RouteOutcome.BinaryResponse bin ->
                sendBytes(exchange, bin.status(), bin.contentType(), bin.body());
            case ApiRouter.RouteOutcome.SseRun sseRun -> streamSseRun(exchange, sseRun);
        }
    }

    private void streamSseRun(HttpExchange exchange, ApiRouter.RouteOutcome.SseRun sseRun) throws IOException {
        applySecurityHeaders(exchange.getResponseHeaders());
        exchange.getResponseHeaders().set("Content-Type", SseStream.CONTENT_TYPE);
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, 0);

        SseStream stream = new SseStream(exchange.getResponseBody());
        registerStream(stream);
        try {
            drainEvents(sseRun, stream);
        } finally {
            unregisterStream(stream);
            stream.close();
        }
    }

    private void drainEvents(ApiRouter.RouteOutcome.SseRun sseRun, SseStream stream) {
        String runId = sseRun.runId();
        long pollMs = Math.max(50L, sseKeepalive.toMillis());
        try {
            while (stream.isOpen()) {
                Optional<RunEvent> eventOpt = sseRun.pollEvent(pollMs);
                if (eventOpt.isEmpty()) {
                    if (!stream.sendComment("keepalive")) {
                        router.cancelRun(runId);
                        return;
                    }
                    continue;
                }
                RunEvent event = eventOpt.get();
                String payload = JsonCodec.stringify(ApiPayloads.runEventJson(event));
                if (!stream.send(event.eventType(), payload)) {
                    router.cancelRun(runId);
                    return;
                }
                if (event instanceof RunEvent.RunFinished || event instanceof RunEvent.RunCancelled) {
                    return;
                }
            }
            router.cancelRun(runId);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            router.cancelRun(runId);
        }
    }

    private static Optional<String> readRequestBody(HttpExchange exchange, Headers headers) throws IOException {
        String contentLength = firstHeader(headers, "Content-Length");
        if (!contentLength.isBlank()) {
            try {
                if (Long.parseLong(contentLength.trim()) > MAX_REQUEST_BODY_BYTES) {
                    return Optional.empty();
                }
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
        }
        try (InputStream in = exchange.getRequestBody()) {
            return readBoundedUtf8(in);
        }
    }

    private static Optional<String> readBoundedUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int total = 0;
        int read;
        while ((read = in.read(buf)) != -1) {
            total += read;
            if (total > MAX_REQUEST_BODY_BYTES) {
                return Optional.empty();
            }
            out.write(buf, 0, read);
        }
        return Optional.of(out.toString(StandardCharsets.UTF_8));
    }

    private static void sendJson(HttpExchange exchange, int status, String jsonBody) throws IOException {
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        sendBytes(exchange, status, "application/json; charset=utf-8", bytes);
    }

    private static void sendBytes(HttpExchange exchange, int status, String contentType, byte[] bytes)
            throws IOException {
        Headers headers = exchange.getResponseHeaders();
        applySecurityHeaders(headers);
        headers.set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendErrorBestEffort(HttpExchange exchange, int status, String message) {
        try {
            sendJson(exchange, status, JsonCodec.stringify(ApiPayloads.errorJson(message)));
        } catch (IOException ignored) {
            // Response already committed or client disconnected.
        }
    }

    private static void applySecurityHeaders(Headers headers) {
        headers.set("Content-Security-Policy", CSP_HEADER);
        headers.set("X-Frame-Options", "DENY");
        headers.set("X-Content-Type-Options", "nosniff");
    }

    private static String firstHeader(Headers headers, String name) {
        String value = headers.getFirst(name);
        return value != null ? value : "";
    }

    private void registerStream(SseStream stream) {
        activeStreams.updateAndGet(current -> {
            SseStream[] base = current != null ? current : EMPTY_STREAMS;
            SseStream[] next = Arrays.copyOf(base, base.length + 1);
            next[base.length] = stream;
            return next;
        });
    }

    private void unregisterStream(SseStream stream) {
        activeStreams.updateAndGet(current -> {
            SseStream[] base = current != null ? current : EMPTY_STREAMS;
            return Arrays.stream(base).filter(s -> s != stream).toArray(SseStream[]::new);
        });
    }

    private void closeAllStreams() {
        SseStream[] snapshot = activeStreams.getAndSet(EMPTY_STREAMS);
        if (snapshot == null) {
            return;
        }
        for (SseStream stream : snapshot) {
            stream.close();
        }
    }

    private record RunningState(HttpServer server, ExecutorService executor, int port) {}
}
