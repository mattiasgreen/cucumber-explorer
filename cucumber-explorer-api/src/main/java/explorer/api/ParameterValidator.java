package explorer.api;

import java.util.Map;

/**
 * Validates Run Parameter values for a given {@link SliceDescriptor}, returning a map of
 * parameter name to human-readable validation error message (empty map when valid).
 */
@FunctionalInterface
public interface ParameterValidator {
    Map<String, String> validate(SliceDescriptor slice, Map<String, Object> values);
}
