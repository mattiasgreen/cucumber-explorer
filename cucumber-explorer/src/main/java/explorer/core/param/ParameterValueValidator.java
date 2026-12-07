package explorer.core.param;

import explorer.api.RunParameter;
import explorer.api.Secret;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Package-private pure value coercion and per-parameter validation helpers for {@link ParameterEngine}.
 */
final class ParameterValueValidator {

    private static final Pattern LIST_SPLIT_PATTERN = Pattern.compile("[,\\r\\n]+");

    private ParameterValueValidator() {}

    static void validateSingleParameter(
            RunParameter param,
            boolean required,
            Map<String, Object> submittedValues,
            Map<String, Object> runValues,
            Map<String, String> fieldErrors) {
        String name = param.name();
        Object rawValue;
        if (submittedValues.containsKey(name)) {
            rawValue = Objects.requireNonNull(submittedValues.get(name), "submitted value for " + name);
        } else if (param.defaultValue().isPresent()) {
            rawValue = param.defaultValue().get();
        } else {
            recordMissingIfRequired(param, required, fieldErrors);
            return;
        }

        switch (param.type()) {
            case STRING, SINGLE_SELECT -> validateText(param, required, rawValue, runValues, fieldErrors);
            case BOOLEAN -> validateBoolean(param, required, rawValue, runValues, fieldErrors);
            case MULTI_SELECT, STRING_LIST -> validateList(param, required, rawValue, runValues, fieldErrors);
            case SECRET -> validateSecret(param, required, rawValue, runValues, fieldErrors);
        }
    }

    static Optional<Secret<String>> wrapSecret(Object rawValue) {
        if (rawValue instanceof Secret<?> secret) {
            @SuppressWarnings("unchecked")
            Secret<String> cast = (Secret<String>) secret;
            return Optional.of(cast);
        }
        if (rawValue instanceof String str && !str.isBlank()) {
            return Optional.of(new Secret<>(str));
        }
        return Optional.empty();
    }

    static Optional<Boolean> parseBoolean(Object rawValue) {
        if (rawValue instanceof Boolean bool) {
            return Optional.of(bool);
        }
        if (rawValue instanceof String str) {
            String normalized = str.trim().toLowerCase(Locale.ROOT);
            if ("true".equals(normalized)) {
                return Optional.of(Boolean.TRUE);
            }
            if ("false".equals(normalized)) {
                return Optional.of(Boolean.FALSE);
            }
        }
        return Optional.empty();
    }

    static Object copyIfList(Object value) {
        return value instanceof List<?> list ? List.copyOf(list) : value;
    }

    private static void validateText(
            RunParameter param,
            boolean required,
            Object rawValue,
            Map<String, Object> runValues,
            Map<String, String> fieldErrors) {
        String str = rawValue.toString();
        if (str.isBlank()) {
            recordMissingIfRequired(param, required, fieldErrors);
            return;
        }
        if (param.type() == RunParameter.Type.SINGLE_SELECT) {
            if (!param.options().contains(str)) {
                fieldErrors.put(param.name(), "Must be one of: " + String.join(", ", param.options()));
                return;
            }
        } else if (param.pattern().isPresent()) {
            String regex = param.pattern().get();
            if (!Pattern.compile(regex).matcher(str).matches()) {
                fieldErrors.put(param.name(), "Value does not match required pattern: " + regex);
                return;
            }
        }
        runValues.put(param.name(), str);
    }

    private static void validateBoolean(
            RunParameter param,
            boolean required,
            Object rawValue,
            Map<String, Object> runValues,
            Map<String, String> fieldErrors) {
        if (rawValue instanceof String str && str.isBlank()) {
            recordMissingIfRequired(param, required, fieldErrors);
            return;
        }
        Optional<Boolean> parsed = parseBoolean(rawValue);
        if (parsed.isEmpty()) {
            fieldErrors.put(param.name(), "Must be true or false");
            return;
        }
        runValues.put(param.name(), parsed.get());
    }

    private static void validateList(
            RunParameter param,
            boolean required,
            Object rawValue,
            Map<String, Object> runValues,
            Map<String, String> fieldErrors) {
        List<String> values = coerceToStringList(rawValue);
        if (values.isEmpty()) {
            recordMissingIfRequired(param, required, fieldErrors);
            return;
        }
        if (param.type() == RunParameter.Type.MULTI_SELECT) {
            List<String> invalid = findInvalidOptions(values, param.options());
            if (!invalid.isEmpty()) {
                fieldErrors.put(
                        param.name(),
                        "Invalid option(s): "
                                + String.join(", ", invalid)
                                + ". Allowed: "
                                + String.join(", ", param.options()));
                return;
            }
        }
        runValues.put(param.name(), values);
    }

    private static List<String> findInvalidOptions(List<String> values, List<String> allowed) {
        List<String> invalid = new ArrayList<>();
        for (String item : values) {
            if (!allowed.contains(item)) {
                invalid.add(item);
            }
        }
        return invalid;
    }

    private static void validateSecret(
            RunParameter param,
            boolean required,
            Object rawValue,
            Map<String, Object> runValues,
            Map<String, String> fieldErrors) {
        if (rawValue instanceof Secret<?> secret) {
            runValues.put(param.name(), secret);
            return;
        }
        if (rawValue instanceof String str) {
            if (str.isBlank()) {
                recordMissingIfRequired(param, required, fieldErrors);
                return;
            }
            runValues.put(param.name(), new Secret<>(str));
            return;
        }
        fieldErrors.put(param.name(), "Invalid secret parameter value");
    }

    private static List<String> coerceToStringList(Object rawValue) {
        if (rawValue instanceof List<?> list) {
            List<String> items = new ArrayList<>(list.size());
            for (Object element : list) {
                String trimmed = Objects.requireNonNull(element, "list element").toString().trim();
                if (!trimmed.isEmpty()) {
                    items.add(trimmed);
                }
            }
            return List.copyOf(items);
        }
        String text = rawValue.toString();
        if (text.isBlank()) {
            return List.of();
        }
        String[] parts = LIST_SPLIT_PATTERN.split(text, -1);
        List<String> items = new ArrayList<>(parts.length);
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                items.add(trimmed);
            }
        }
        return List.copyOf(items);
    }

    private static void recordMissingIfRequired(
            RunParameter param, boolean required, Map<String, String> fieldErrors) {
        if (required) {
            fieldErrors.put(param.name(), requiredErrorMessage(param.type()));
        }
    }

    private static String requiredErrorMessage(RunParameter.Type type) {
        return switch (type) {
            case MULTI_SELECT -> "At least one option must be selected";
            case STRING_LIST -> "At least one value is required";
            case STRING, BOOLEAN, SINGLE_SELECT, SECRET -> "This parameter is required";
        };
    }
}
