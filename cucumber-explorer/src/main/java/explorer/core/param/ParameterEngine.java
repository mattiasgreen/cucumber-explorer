package explorer.core.param;

import explorer.api.ParameterResolver;
import explorer.api.ParameterValidator;
import explorer.api.Profile;
import explorer.api.RunParameter;
import explorer.api.Secret;
import explorer.api.SliceDescriptor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure stateless Functional Core engine for resolving, projecting, overlaying Profiles onto,
 * and strictly validating Run Parameters against an active {@link SliceDescriptor}.
 */
public final class ParameterEngine {

    private ParameterEngine() {}

    /**
     * Resolves all {@link ParameterResolver}s against {@code slice}, deduplicating by parameter
     * name (first wins, preserving order), computes effective values (submitted overlaid on
     * defaults), and projects each parameter to {@link ParameterVisibility}.
     */
    public static ParameterProjection resolveAndProject(
            SliceDescriptor slice, List<ParameterResolver> resolvers, Map<String, Object> submittedValues) {
        Objects.requireNonNull(slice, "slice");
        Objects.requireNonNull(resolvers, "resolvers");
        Objects.requireNonNull(submittedValues, "submittedValues");

        Map<String, RunParameter> resolved = resolveUnique(slice, resolvers);
        Map<String, Object> effective = computeEffectiveValues(resolved, submittedValues);
        List<ProjectedParameter> projected = new ArrayList<>(resolved.size());
        for (RunParameter param : resolved.values()) {
            ParameterVisibility visibility = computeVisibility(param, effective);
            Optional<Object> projectedDefault =
                    param.type() == RunParameter.Type.SECRET ? Optional.empty() : param.defaultValue();
            projected.add(new ProjectedParameter(
                    param.name(),
                    param.label(),
                    param.description(),
                    param.type(),
                    visibility,
                    projectedDefault,
                    param.options(),
                    param.pattern().orElse(""),
                    param.sourceTag().orElse("")));
        }
        return new ParameterProjection(projected, effective);
    }

    /**
     * Overlays matching {@link Profile} values onto {@code currentValues} for parameters present
     * in {@code projected}, never injecting parameters irrelevant to the active Slice.
     */
    public static Map<String, Object> applyProfile(
            Profile profile, List<ProjectedParameter> projected, Map<String, Object> currentValues) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(projected, "projected");
        Objects.requireNonNull(currentValues, "currentValues");

        Map<String, RunParameter.Type> allowedTypes = new LinkedHashMap<>();
        for (ProjectedParameter param : projected) {
            allowedTypes.put(param.name(), param.type());
        }

        Map<String, Object> merged = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : currentValues.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "currentValues key");
            Object val = Objects.requireNonNull(entry.getValue(), "currentValues value for " + key);
            merged.put(key, ParameterValueValidator.copyIfList(val));
        }

        for (Map.Entry<String, Object> entry : profile.values().entrySet()) {
            String key = entry.getKey();
            RunParameter.Type type = allowedTypes.get(key);
            if (type == null) {
                continue;
            }
            Object raw = entry.getValue();
            if (type == RunParameter.Type.SECRET) {
                ParameterValueValidator.wrapSecret(raw).ifPresent(secret -> merged.put(key, secret));
            } else {
                merged.put(key, ParameterValueValidator.copyIfList(raw));
            }
        }
        return Collections.unmodifiableMap(merged);
    }

    /**
     * Performs strict upfront validation against {@code slice}, rejecting unknown parameter names,
     * checking required visibility, allowed options, regex patterns, type coercions, and invoking
     * consumer {@link ParameterValidator} hooks.
     */
    public static ValidationOutcome validateAndResolve(
            SliceDescriptor slice,
            List<ParameterResolver> resolvers,
            List<ParameterValidator> validators,
            Map<String, Object> submittedValues) {
        Objects.requireNonNull(slice, "slice");
        Objects.requireNonNull(resolvers, "resolvers");
        Objects.requireNonNull(validators, "validators");
        Objects.requireNonNull(submittedValues, "submittedValues");

        Map<String, RunParameter> resolved = resolveUnique(slice, resolvers);
        Map<String, String> fieldErrors = new LinkedHashMap<>();

        for (String submittedKey : submittedValues.keySet()) {
            Objects.requireNonNull(submittedKey, "submittedValues key");
            if (!resolved.containsKey(submittedKey)) {
                fieldErrors.put(submittedKey, "Unknown parameter: " + submittedKey);
            }
        }

        Map<String, Object> effective = computeEffectiveValues(resolved, submittedValues);
        Map<String, Object> runValues = new LinkedHashMap<>();

        for (RunParameter param : resolved.values()) {
            ParameterVisibility visibility = computeVisibility(param, effective);
            if (visibility == ParameterVisibility.HIDDEN) {
                continue;
            }
            boolean required = visibility == ParameterVisibility.REQUIRED;
            ParameterValueValidator.validateSingleParameter(param, required, submittedValues, runValues, fieldErrors);
        }

        invokeConsumerValidators(slice, validators, runValues, fieldErrors);

        if (fieldErrors.isEmpty()) {
            return new ValidationOutcome.Valid(runValues);
        }
        return new ValidationOutcome.Invalid(fieldErrors);
    }

    /**
     * Prepares submitted parameters for stateless on-demand Baseline convergence: wraps any
     * parameter declared as {@link RunParameter.Type#SECRET} by any resolver across
     * {@code probeSlices} in {@link Secret}, while preserving all other submitted parameters as
     * immutable values.
     */
    public static Map<String, Object> prepareBaselineParameters(
            List<SliceDescriptor> probeSlices,
            List<ParameterResolver> resolvers,
            Map<String, Object> submittedValues) {
        Objects.requireNonNull(probeSlices, "probeSlices");
        Objects.requireNonNull(resolvers, "resolvers");
        Objects.requireNonNull(submittedValues, "submittedValues");

        Set<String> secretNames = collectSecretParameterNames(probeSlices, resolvers);
        Map<String, Object> prepared = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : submittedValues.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "submittedValues key");
            Object raw = Objects.requireNonNull(entry.getValue(), "submittedValues value for " + key);
            if (secretNames.contains(key)) {
                ParameterValueValidator.wrapSecret(raw).ifPresent(secret -> prepared.put(key, secret));
            } else {
                prepared.put(key, ParameterValueValidator.copyIfList(raw));
            }
        }
        return Collections.unmodifiableMap(prepared);
    }

    private static Set<String> collectSecretParameterNames(
            List<SliceDescriptor> probeSlices, List<ParameterResolver> resolvers) {
        Set<String> secretNames = new HashSet<>();
        for (SliceDescriptor slice : probeSlices) {
            for (ParameterResolver resolver : resolvers) {
                List<RunParameter> params = Objects.requireNonNull(resolver.resolve(slice), "resolver result");
                for (RunParameter param : params) {
                    if (param.type() == RunParameter.Type.SECRET) {
                        secretNames.add(param.name());
                    }
                }
            }
        }
        return secretNames;
    }

    private static Map<String, RunParameter> resolveUnique(
            SliceDescriptor slice, List<ParameterResolver> resolvers) {
        Map<String, RunParameter> unique = new LinkedHashMap<>();
        for (ParameterResolver resolver : resolvers) {
            Objects.requireNonNull(resolver, "resolver");
            List<RunParameter> params = Objects.requireNonNull(resolver.resolve(slice), "resolver result");
            for (RunParameter param : params) {
                Objects.requireNonNull(param, "resolved parameter");
                unique.putIfAbsent(param.name(), param);
            }
        }
        return unique;
    }

    private static Map<String, Object> computeEffectiveValues(
            Map<String, RunParameter> resolved, Map<String, Object> submittedValues) {
        Map<String, Object> effective = new LinkedHashMap<>();
        for (RunParameter param : resolved.values()) {
            String name = param.name();
            if (submittedValues.containsKey(name)) {
                Object submitted = Objects.requireNonNull(submittedValues.get(name), "submitted value for " + name);
                putEffectiveValue(param, submitted, effective);
            } else if (param.defaultValue().isPresent()) {
                putEffectiveValue(param, param.defaultValue().get(), effective);
            }
        }
        return effective;
    }

    private static void putEffectiveValue(
            RunParameter param, Object rawValue, Map<String, Object> effective) {
        if (param.type() == RunParameter.Type.SECRET) {
            ParameterValueValidator.wrapSecret(rawValue).ifPresent(secret -> effective.put(param.name(), secret));
            return;
        }
        if (param.type() == RunParameter.Type.BOOLEAN) {
            Optional<Boolean> parsed = ParameterValueValidator.parseBoolean(rawValue);
            effective.put(param.name(), parsed.isPresent() ? parsed.get() : rawValue);
            return;
        }
        effective.put(param.name(), ParameterValueValidator.copyIfList(rawValue));
    }

    private static ParameterVisibility computeVisibility(
            RunParameter param, Map<String, Object> effectiveValues) {
        if (param.visibleWhen().isPresent() && !matchesCondition(param.visibleWhen().get(), effectiveValues)) {
            return ParameterVisibility.HIDDEN;
        }
        if (param.required()) {
            return ParameterVisibility.REQUIRED;
        }
        if (param.requiredWhen().isPresent() && matchesCondition(param.requiredWhen().get(), effectiveValues)) {
            return ParameterVisibility.REQUIRED;
        }
        return ParameterVisibility.OPTIONAL;
    }

    private static boolean matchesCondition(
            RunParameter.Condition condition, Map<String, Object> effectiveValues) {
        Object actual = effectiveValues.get(condition.parameterName());
        if (actual == null || actual instanceof Secret<?>) {
            return false;
        }
        String expected = condition.expectedValue();
        if (actual instanceof String str) {
            return expected.equals(str);
        }
        if (actual instanceof Boolean bool) {
            return expected.equalsIgnoreCase(bool.toString());
        }
        if (actual instanceof List<?> list) {
            for (Object item : list) {
                if (expected.equals(item.toString())) {
                    return true;
                }
            }
            return false;
        }
        return expected.equals(actual.toString());
    }

    private static void invokeConsumerValidators(
            SliceDescriptor slice,
            List<ParameterValidator> validators,
            Map<String, Object> runValues,
            Map<String, String> fieldErrors) {
        Map<String, Object> readOnlyValues = Collections.unmodifiableMap(runValues);
        for (ParameterValidator validator : validators) {
            Objects.requireNonNull(validator, "validator");
            Map<String, String> customErrors =
                    Objects.requireNonNull(validator.validate(slice, readOnlyValues), "validator result");
            for (Map.Entry<String, String> entry : customErrors.entrySet()) {
                String key = Objects.requireNonNull(entry.getKey(), "validator error key");
                String msg = Objects.requireNonNull(entry.getValue(), "validator error message");
                if (!msg.isBlank()) {
                    fieldErrors.putIfAbsent(key, msg);
                }
            }
        }
    }
}
