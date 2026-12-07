package explorer.core.run;

import explorer.api.ParameterResolver;
import explorer.api.ParameterValidator;
import java.util.List;
import java.util.Objects;

/**
 * Immutable configuration value object for {@code ExplorerRuntime}.
 */
public record RuntimeConfig(
        List<String> gluePaths,
        List<ParameterResolver> resolvers,
        List<ParameterValidator> validators,
        int maxConcurrentRuns) {

    public static final int DEFAULT_MAX_CONCURRENT_RUNS = 4;

    public RuntimeConfig {
        gluePaths = List.copyOf(Objects.requireNonNull(gluePaths, "gluePaths"));
        resolvers = List.copyOf(Objects.requireNonNull(resolvers, "resolvers"));
        validators = List.copyOf(Objects.requireNonNull(validators, "validators"));
        if (maxConcurrentRuns < 1) {
            throw new IllegalArgumentException("maxConcurrentRuns must be >= 1, got " + maxConcurrentRuns);
        }
    }

    public static RuntimeConfig of(List<String> gluePaths) {
        return new RuntimeConfig(gluePaths, List.of(), List.of(), DEFAULT_MAX_CONCURRENT_RUNS);
    }
}
