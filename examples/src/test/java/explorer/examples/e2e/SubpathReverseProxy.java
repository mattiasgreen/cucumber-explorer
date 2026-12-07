package explorer.examples.e2e;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight reverse proxy on an ephemeral port that mounts the Explorer server under a
 * configurable subpath prefix (e.g. {@code /explorer}) to verify subpath asset and API parity.
 */
final class SubpathReverseProxy implements AutoCloseable {

    private final String prefix;
    private final String upstreamBaseUrl;
    private final HttpServer server;
    private final ExecutorService executor;
    private final HttpClient httpClient;

    SubpathReverseProxy(String prefix, String upstreamBaseUrl) throws IOException {
        this.prefix = prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix;
        this.upstreamBaseUrl = upstreamBaseUrl.endsWith("/")
                ? upstreamBaseUrl.substring(0, upstreamBaseUrl.length() - 1)
                : upstreamBaseUrl;
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
        this.server.setExecutor(executor);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        this.server.createContext("/", this::handle);
    }

    void start() {
        server.start();
    }

    String subpathBaseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + prefix + "/";
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String rawPath = exchange.getRequestURI().getRawPath();
            String rawQuery = exchange.getRequestURI().getRawQuery();

            if (rawPath.equals(prefix)) {
                String location = prefix + "/" + (rawQuery != null ? "?" + rawQuery : "");
                exchange.getResponseHeaders().set("Location", location);
                exchange.sendResponseHeaders(302, -1);
                return;
            }
            if (!rawPath.startsWith(prefix + "/")) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }

            String strippedPath = rawPath.substring(prefix.length());
            String targetUrl = upstreamBaseUrl + strippedPath + (rawQuery != null ? "?" + rawQuery : "");

            byte[] reqBody = exchange.getRequestBody().readAllBytes();
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(URI.create(targetUrl))
                    .timeout(Duration.ofSeconds(30))
                    .method(
                            exchange.getRequestMethod(),
                            reqBody.length == 0
                                    ? HttpRequest.BodyPublishers.noBody()
                                    : HttpRequest.BodyPublishers.ofByteArray(reqBody));

            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            if (contentType != null) {
                reqBuilder.header("Content-Type", contentType);
            }
            String accept = exchange.getRequestHeaders().getFirst("Accept");
            if (accept != null) {
                reqBuilder.header("Accept", accept);
            }

            HttpResponse<InputStream> upstream =
                    httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());

            for (Map.Entry<String, List<String>> entry : upstream.headers().map().entrySet()) {
                String name = entry.getKey();
                if (name == null
                        || name.equalsIgnoreCase("transfer-encoding")
                        || name.equalsIgnoreCase("content-length")
                        || name.equalsIgnoreCase("connection")
                        || name.startsWith(":")) {
                    continue;
                }
                for (String value : entry.getValue()) {
                    exchange.getResponseHeaders().add(name, value);
                }
            }

            exchange.sendResponseHeaders(upstream.statusCode(), 0);
            try (InputStream in = upstream.body();
                    OutputStream out = exchange.getResponseBody()) {
                byte[] buffer = new byte[4096];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    out.flush();
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            exchange.sendResponseHeaders(502, -1);
        } finally {
            exchange.close();
        }
    }
}
