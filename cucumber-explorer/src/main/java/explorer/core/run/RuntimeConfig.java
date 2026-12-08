package explorer.core.run;

import explorer.api.ParameterResolver;
import explorer.api.ParameterValidator;
import explorer.api.TeardownCallback;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable configuration value object for {@code ExplorerRuntime}.
 */
public record RuntimeConfig(
        List<String> gluePaths,
        List<ParameterResolver> resolvers,
        List<ParameterValidator> validators,
        int maxConcurrentRuns,
        Optional<TeardownCallback> teardownCallback) {

    public static final int DEFAULT_MAX_CONCURRENT_RUNS = 4;

    public RuntimeConfig {
        gluePaths = List.copyOf(Objects.requireNonNull(gluePaths, "gluePaths"));
        resolvers = List.copyOf(Objects.requireNonNull(resolvers, "resolvers"));
        validators = List.copyOf(Objects.requireNonNull(validators, "validators"));
        if (maxConcurrentRuns < 1) {
            throw new IllegalArgumentException("maxConcurrentRuns must be >= 1, got " + maxConcurrentRuns);
        }
        Objects.requireNonNull(teardownCallback, "teardownCallback");
    }

    public RuntimeConfig(
            List<String> gluePaths,
            List<ParameterResolver> resolvers,
            List<ParameterValidator> validators,
            int maxConcurrentRuns) {
        this(gluePaths, resolvers, validators, maxConcurrentRuns, Optional.empty());
    }

    public boolean teardownSupported() {
        return teardownCallback.isPresent();
    }

    public static RuntimeConfig of(List<String> gluePaths) {
        return new RuntimeConfig(gluePaths, List.of(), List.of(), DEFAULT_MAX_CONCURRENT_RUNS, Optional.empty());
    }
}
