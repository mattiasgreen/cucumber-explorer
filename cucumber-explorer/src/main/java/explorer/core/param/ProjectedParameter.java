package explorer.core.param;

import explorer.api.RunParameter;
import explorer.api.Secret;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable UI/API projection of a resolved {@link RunParameter} for the active Slice.
 * Never exposes a default value for {@link RunParameter.Type#SECRET} parameters.
 */
public record ProjectedParameter(
        String name,
        String label,
        String description,
        RunParameter.Type type,
        ParameterVisibility visibility,
        Optional<Object> defaultValue,
        List<String> options,
        String pattern,
        String sourceTag) {

    public ProjectedParameter {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(visibility, "visibility");
        Objects.requireNonNull(defaultValue, "defaultValue");
        options = List.copyOf(Objects.requireNonNull(options, "options"));
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(sourceTag, "sourceTag");
        if (name.isBlank()) {
            throw new IllegalArgumentException("ProjectedParameter name must not be blank");
        }
        if (label.isBlank()) {
            throw new IllegalArgumentException("ProjectedParameter label must not be blank");
        }
        if (type == RunParameter.Type.SECRET || defaultValue.isEmpty()) {
            defaultValue = Optional.empty();
        } else {
            Object raw = defaultValue.get();
            if (raw instanceof Secret<?>) {
                defaultValue = Optional.empty();
            } else if (raw instanceof List<?> list) {
                defaultValue = Optional.of(List.copyOf(list));
            }
        }
    }
}
