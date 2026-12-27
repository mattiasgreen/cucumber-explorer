package explorer.core.run;

import explorer.core.catalog.SliceOverrides;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable request to start a single exploratory Run of a Scenario or 1..N Slice.
 */
public record RunRequest(
        String featureUri,
        int scenarioIndex,
        int stopAtStep,
        SliceOverrides overrides,
        Map<String, Object> submittedParameters,
        boolean teardownEnabled,
        boolean resetToBaselineBeforeRun) {

    public RunRequest {
        Objects.requireNonNull(featureUri, "featureUri");
        if (scenarioIndex < 0) {
            throw new IllegalArgumentException("scenarioIndex must be >= 0");
        }
        Objects.requireNonNull(overrides, "overrides");
        Objects.requireNonNull(submittedParameters, "submittedParameters");
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : submittedParameters.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "parameter key");
            Object val = Objects.requireNonNull(entry.getValue(), "parameter value for " + key);
            copy.put(key, val);
        }
        submittedParameters = Collections.unmodifiableMap(copy);
    }

    public RunRequest(
            String featureUri,
            int scenarioIndex,
            int stopAtStep,
            SliceOverrides overrides,
            Map<String, Object> submittedParameters,
            boolean teardownEnabled) {
        this(featureUri, scenarioIndex, stopAtStep, overrides, submittedParameters, teardownEnabled, false);
    }

    public static RunRequest exploratory(
            String featureUri, int scenarioIndex, int stopAtStep, Map<String, Object> submittedParameters) {
        return new RunRequest(
                featureUri, scenarioIndex, stopAtStep, SliceOverrides.none(), submittedParameters, false, false);
    }
}
