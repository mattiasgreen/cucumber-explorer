package explorer.core.wire;

import explorer.core.run.RuntimeConfig;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable HTTP server binding and security configuration with environment-variable overrides.
 */
public record ServerConfig(String bindHost, int port, List<String> allowedHosts, int maxConcurrentRuns) {

    public static final String DEFAULT_BIND_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 8090;
    public static final String ENV_BIND_HOST = "EXPLORER_BIND_HOST";
    public static final String ENV_PORT = "EXPLORER_PORT";
    public static final String ENV_ALLOWED_HOSTS = "EXPLORER_ALLOWED_HOSTS";

    public ServerConfig {
        Objects.requireNonNull(bindHost, "bindHost");
        if (bindHost.isBlank()) {
            throw new IllegalArgumentException("bindHost must not be blank");
        }
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("port must be in 0..65535, got " + port);
        }
        allowedHosts = List.copyOf(Objects.requireNonNull(allowedHosts, "allowedHosts"));
        if (maxConcurrentRuns < 1) {
            throw new IllegalArgumentException("maxConcurrentRuns must be >= 1, got " + maxConcurrentRuns);
        }
    }

    public static ServerConfig defaults() {
        return new ServerConfig(DEFAULT_BIND_HOST, DEFAULT_PORT, List.of(), RuntimeConfig.DEFAULT_MAX_CONCURRENT_RUNS);
    }

    public static ServerConfig resolve(
            String configuredBindHost,
            int configuredPort,
            List<String> configuredAllowedHosts,
            int maxConcurrentRuns,
            Map<String, String> env) {
        Objects.requireNonNull(configuredBindHost, "configuredBindHost");
        Objects.requireNonNull(configuredAllowedHosts, "configuredAllowedHosts");
        Objects.requireNonNull(env, "env");

        String envHost = Objects.requireNonNullElse(env.get(ENV_BIND_HOST), "");
        String resolvedHost = !envHost.isBlank() ? envHost.trim() : configuredBindHost.trim();
        int resolvedPort = resolvePort(configuredPort, Objects.requireNonNullElse(env.get(ENV_PORT), ""));
        List<String> hosts =
                collectAllowedHosts(configuredAllowedHosts, Objects.requireNonNullElse(env.get(ENV_ALLOWED_HOSTS), ""));
        return new ServerConfig(resolvedHost, resolvedPort, hosts, maxConcurrentRuns);
    }

    private static int resolvePort(int configuredPort, String envPort) {
        if (envPort.isBlank()) {
            return configuredPort;
        }
        try {
            return Integer.parseInt(envPort.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid " + ENV_PORT + " value: " + envPort, ex);
        }
    }

    private static List<String> collectAllowedHosts(List<String> configuredAllowedHosts, String envAllowed) {
        Set<String> hosts = new LinkedHashSet<>();
        addNonBlank(hosts, configuredAllowedHosts);
        if (!envAllowed.isBlank()) {
            addNonBlank(hosts, List.of(envAllowed.split(",", -1)));
        }
        return new ArrayList<>(hosts);
    }

    private static void addNonBlank(Set<String> target, List<String> candidates) {
        for (String item : candidates) {
            if (item != null && !item.isBlank()) {
                target.add(item.trim());
            }
        }
    }
}
