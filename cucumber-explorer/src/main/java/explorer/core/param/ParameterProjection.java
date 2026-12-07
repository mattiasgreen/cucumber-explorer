package explorer.core.param;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Result of projecting all Run Parameters applicable to an active Slice together with their
 * effective values (with {@code SECRET} values wrapped in {@link explorer.api.Secret}).
 */
public record ParameterProjection(
        List<ProjectedParameter> parameters, Map<String, Object> effectiveValues) {

    public ParameterProjection {
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        Objects.requireNonNull(effectiveValues, "effectiveValues");
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : effectiveValues.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "effectiveValues key");
            Object val = Objects.requireNonNull(entry.getValue(), "effectiveValues value for " + key);
            copy.put(key, val instanceof List<?> list ? List.copyOf(list) : val);
        }
        effectiveValues = Collections.unmodifiableMap(copy);
    }
}
