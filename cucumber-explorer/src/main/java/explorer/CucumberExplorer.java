package explorer;

import explorer.api.ParameterResolver;
import explorer.api.ParameterValidator;
import explorer.api.Profile;
import explorer.api.RunParameter;
import explorer.api.TeardownCallback;
import explorer.core.common.BuildProvenance;
import explorer.core.run.RuntimeConfig;
import explorer.core.wire.HttpSecurityPolicy;
import explorer.core.wire.ProfileCatalog;
import explorer.core.wire.RouterConfig;
import explorer.core.wire.RuntimeInfo;
import explorer.core.wire.ServerConfig;
import explorer.platform.BuildProvenanceLoader;
import explorer.platform.ClasspathAndFileFeatureSource;
import explorer.platform.CucumberSliceExecutor;
import explorer.platform.StructuredStdoutTelemetry;
import explorer.platform.SystemClock;
import explorer.shell.CatalogLoader;
import explorer.shell.ExplorerRuntime;
import explorer.shell.FlightRecorder;
import explorer.shell.FlightRecordingTelemetry;
import explorer.shell.ports.ClockPort;
import explorer.shell.ports.TelemetryPort;
import explorer.web.ApiRouter;
import explorer.web.ExplorerHttpServer;
import explorer.web.StaticAssets;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;

/**
 * Fluent consumer entry point (Composition Root) for launching the embedded Cucumber Explorer
 * HTTP/SSE workbench over JDK {@code HttpServer} + virtual threads.
 */
public final class CucumberExplorer {

    private CucumberExplorer() {}

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private final List<String> featureLocations = new ArrayList<>();
        private final List<String> gluePaths = new ArrayList<>();
        private final List<ParameterResolver> parameterResolvers = new ArrayList<>();
        private final List<Profile> profiles = new ArrayList<>();
        private final List<ParameterValidator> validators = new ArrayList<>();
        private final List<String> allowedHosts = new ArrayList<>();
        private String bindHost = ServerConfig.DEFAULT_BIND_HOST;
        private int port = ServerConfig.DEFAULT_PORT;
        private int maxConcurrentRuns = RuntimeConfig.DEFAULT_MAX_CONCURRENT_RUNS;
        private Duration sseKeepalive = ExplorerHttpServer.DEFAULT_SSE_KEEPALIVE;
        private TelemetryPort telemetry = new StructuredStdoutTelemetry();
        private Optional<TeardownCallback> teardownCallback = Optional.empty();
        private Map<String, String> env = System.getenv();

        private Builder() {}

        public Builder features(String... locations) {
            Objects.requireNonNull(locations, "locations");
            for (String loc : locations) {
                featureLocations.add(Objects.requireNonNull(loc, "feature location"));
            }
            return this;
        }

        public Builder features(List<String> locations) {
            Objects.requireNonNull(locations, "locations");
            for (String loc : locations) {
                featureLocations.add(Objects.requireNonNull(loc, "feature location"));
            }
            return this;
        }

        public Builder glue(String... packages) {
            Objects.requireNonNull(packages, "packages");
            for (String pkg : packages) {
                gluePaths.add(Objects.requireNonNull(pkg, "glue package"));
            }
            return this;
        }

        public Builder glue(List<String> packages) {
            Objects.requireNonNull(packages, "packages");
            for (String pkg : packages) {
                gluePaths.add(Objects.requireNonNull(pkg, "glue package"));
            }
            return this;
        }

        public Builder parameter(RunParameter parameter) {
            Objects.requireNonNull(parameter, "parameter");
            parameterResolvers.add(slice -> List.of(parameter));
            return this;
        }

        public Builder parameterResolver(ParameterResolver resolver) {
            parameterResolvers.add(Objects.requireNonNull(resolver, "resolver"));
            return this;
        }

        public Builder profile(Profile profile) {
            profiles.add(Objects.requireNonNull(profile, "profile"));
            return this;
        }

        public Builder validator(ParameterValidator validator) {
            validators.add(Objects.requireNonNull(validator, "validator"));
            return this;
        }

        public Builder port(int port) {
            if (port < 0 || port > 65535) {
                throw new IllegalArgumentException("port must be in 0..65535, got " + port);
            }
            this.port = port;
            return this;
        }

        public Builder bindHost(String bindHost) {
            Objects.requireNonNull(bindHost, "bindHost");
            if (bindHost.isBlank()) {
                throw new IllegalArgumentException("bindHost must not be blank");
            }
            this.bindHost = bindHost;
            return this;
        }

        public Builder allowedHosts(String... hosts) {
            Objects.requireNonNull(hosts, "hosts");
            for (String h : hosts) {
                allowedHosts.add(Objects.requireNonNull(h, "allowed host"));
            }
            return this;
        }

        public Builder allowedHosts(List<String> hosts) {
            Objects.requireNonNull(hosts, "hosts");
            for (String h : hosts) {
                allowedHosts.add(Objects.requireNonNull(h, "allowed host"));
            }
            return this;
        }

        public Builder maxConcurrentRuns(int maxConcurrentRuns) {
            if (maxConcurrentRuns < 1) {
                throw new IllegalArgumentException("maxConcurrentRuns must be >= 1, got " + maxConcurrentRuns);
            }
            this.maxConcurrentRuns = maxConcurrentRuns;
            return this;
        }

        public Builder sseKeepalive(Duration sseKeepalive) {
            this.sseKeepalive = Objects.requireNonNull(sseKeepalive, "sseKeepalive");
            return this;
        }

        public Builder telemetry(TelemetryPort telemetry) {
            this.telemetry = Objects.requireNonNull(telemetry, "telemetry");
            return this;
        }

        public Builder teardownCallback(TeardownCallback teardownCallback) {
            this.teardownCallback = Optional.of(Objects.requireNonNull(teardownCallback, "teardownCallback"));
            return this;
        }

        Builder environment(Map<String, String> env) {
            this.env = Collections.unmodifiableMap(Objects.requireNonNull(env, "env"));
            return this;
        }

        public RunningExplorer start() {
            ServerConfig serverConfig =
                    ServerConfig.resolve(bindHost, port, allowedHosts, maxConcurrentRuns, env);
            ClockPort clock = new SystemClock();
            FlightRecorder flightRecorder = new FlightRecorder(clock);
            TelemetryPort recordingTelemetry = new FlightRecordingTelemetry(telemetry, flightRecorder);

            CatalogLoader catalogLoader = new CatalogLoader(new ClasspathAndFileFeatureSource(featureLocations));
            RuntimeConfig runtimeConfig = new RuntimeConfig(
                    gluePaths, parameterResolvers, validators, serverConfig.maxConcurrentRuns(), teardownCallback);
            ExplorerRuntime runtime = new ExplorerRuntime(
                    catalogLoader, new CucumberSliceExecutor(clock), clock, recordingTelemetry, runtimeConfig);

            BuildProvenance provenance = BuildProvenanceLoader.load();
            RuntimeInfo runtimeInfo = new RuntimeInfo(
                    provenance,
                    System.getProperty("java.version", "unknown"),
                    System.getProperty("os.name", "unknown"));
            HttpSecurityPolicy securityPolicy =
                    new HttpSecurityPolicy(serverConfig.bindHost(), serverConfig.allowedHosts());
            RouterConfig routerConfig = new RouterConfig(
                    runtimeConfig, new ProfileCatalog(profiles), runtimeInfo, securityPolicy);
            ApiRouter router = new ApiRouter(
                    catalogLoader, runtime, routerConfig, flightRecorder, new StaticAssets());

            ExplorerHttpServer httpServer =
                    new ExplorerHttpServer(router, serverConfig.bindHost(), serverConfig.port(), sseKeepalive);
            try {
                httpServer.start();
            } catch (IOException ex) {
                throw new UncheckedIOException(
                        "Failed to start CucumberExplorer on "
                                + serverConfig.bindHost()
                                + ":"
                                + serverConfig.port(),
                        ex);
            }
            return new RunningExplorer(httpServer);
        }

        public void startAndBlock() {
            CountDownLatch shutdown = new CountDownLatch(1);
            try (RunningExplorer running = start()) {
                Thread hook = new Thread(() -> {
                    running.stop();
                    shutdown.countDown();
                }, "cucumber-explorer-shutdown");
                Runtime.getRuntime().addShutdownHook(hook);
                try {
                    shutdown.await();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    removeShutdownHookQuietly(hook);
                }
            }
        }

        private static void removeShutdownHookQuietly(Thread hook) {
            try {
                Runtime.getRuntime().removeShutdownHook(hook);
            } catch (IllegalStateException ignored) {
                // JVM is already shutting down.
            }
        }
    }
}
