package explorer.core.param;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Typed algebraic outcome of upfront Run Parameter validation before a Run launches.
 */
public sealed interface ValidationOutcome permits ValidationOutcome.Valid, ValidationOutcome.Invalid {

    /**
     * All Run Parameters are valid and normalized for {@link explorer.api.RunContext},
     * with {@code SECRET} values wrapped in {@link explorer.api.Secret}.
     */
    record Valid(Map<String, Object> resolvedRunValues) implements ValidationOutcome {

        public Valid {
            Objects.requireNonNull(resolvedRunValues, "resolvedRunValues");
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : resolvedRunValues.entrySet()) {
                String key = Objects.requireNonNull(entry.getKey(), "resolvedRunValues key");
                Object val = Objects.requireNonNull(entry.getValue(), "resolvedRunValues value for " + key);
                copy.put(key, val instanceof List<?> list ? List.copyOf(list) : val);
            }
            resolvedRunValues = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * One or more Run Parameters failed upfront validation; maps parameter name to error message.
     */
    record Invalid(Map<String, String> fieldErrors) implements ValidationOutcome {

        public Invalid {
            Objects.requireNonNull(fieldErrors, "fieldErrors");
            if (fieldErrors.isEmpty()) {
                throw new IllegalArgumentException("ValidationOutcome.Invalid requires at least one field error");
            }
            Map<String, String> copy = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : fieldErrors.entrySet()) {
                String key = Objects.requireNonNull(entry.getKey(), "fieldErrors key");
                String msg = Objects.requireNonNull(entry.getValue(), "fieldErrors value for " + key);
                copy.put(key, msg);
            }
            fieldErrors = Collections.unmodifiableMap(copy);
        }
    }
}
