package explorer;

import explorer.web.ExplorerHttpServer;
import java.util.Objects;

/**
 * Handle to a running embedded {@link CucumberExplorer} server.
 */
public final class RunningExplorer implements AutoCloseable {

    private final ExplorerHttpServer server;

    RunningExplorer(ExplorerHttpServer server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    public int port() {
        return server.port();
    }

    public String baseUrl() {
        return server.baseUrl();
    }

    public void stop() {
        server.stop();
    }

    @Override
    public void close() {
        stop();
    }
}
