package explorer.core.wire;

import explorer.core.catalog.SliceOverrides;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable parsed payload for {@code POST /api/preview}.
 * {@code stopAtStep == 0} indicates "all steps in scenario" when omitted from the request.
 */
public record PreviewRequest(
        String featureUri,
        int scenarioIndex,
        int stopAtStep,
        boolean stopAtStepProvided,
        SliceOverrides overrides,
        Map<String, Object> paramValues) {

    public PreviewRequest {
        Objects.requireNonNull(featureUri, "featureUri");
        if (scenarioIndex < 0) {
            throw new IllegalArgumentException("scenarioIndex must be >= 0");
        }
        Objects.requireNonNull(overrides, "overrides");
        Objects.requireNonNull(paramValues, "paramValues");
        paramValues = Collections.unmodifiableMap(new LinkedHashMap<>(paramValues));
    }
}
