package explorer.examples.steps;

import explorer.examples.portal.DummyPortalServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Manages the base URL of the in-process {@link DummyPortalServer} for both normal CI test runs
 * (lazily started on an ephemeral port) and Explorer workbench runs (bound to a configured port).
 */
public final class PortalRuntime {

    private static final AtomicReference<String> BASE_URL = new AtomicReference<>();
    private static final AtomicReference<DummyPortalServer> OWNED_SERVER = new AtomicReference<>();

    private PortalRuntime() {}

    public static void useExternalServer(String baseUrl) {
        BASE_URL.set(baseUrl);
    }

    public static String baseUrl() {
        String existing = BASE_URL.get();
        if (existing != null) {
            return existing;
        }
        synchronized (PortalRuntime.class) {
            existing = BASE_URL.get();
            if (existing != null) {
                return existing;
            }
            try {
                DummyPortalServer server = new DummyPortalServer("127.0.0.1", 0);
                server.start();
                OWNED_SERVER.set(server);
                BASE_URL.set(server.baseUrl());
                Runtime.getRuntime().addShutdownHook(new Thread(server::close, "examples-portal-shutdown"));
                return server.baseUrl();
            } catch (IOException ex) {
                throw new UncheckedIOException("Failed to start in-process DummyPortalServer", ex);
            }
        }
    }

    public static DummyPortalServer ownedServer() {
        return OWNED_SERVER.get();
    }
}
