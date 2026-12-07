package explorer.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Consumer-declared, typed runtime input surfaced in the Web UI and exposed to step definitions
 * through {@link RunContext}.
 */
public final class RunParameter {

    public enum Type {
        STRING,
        BOOLEAN,
        SINGLE_SELECT,
        MULTI_SELECT,
        STRING_LIST,
        SECRET
    }

    public record Condition(String parameterName, String expectedValue) {
        public Condition {
            Objects.requireNonNull(parameterName, "parameterName");
            Objects.requireNonNull(expectedValue, "expectedValue");
            if (parameterName.isBlank()) {
                throw new IllegalArgumentException("Condition parameterName must not be blank");
            }
        }
    }

    private final String name;
    private final Type type;
    private final String label;
    private final String description;
    private final boolean required;
    private final Optional<Object> defaultValue;
    private final List<String> options;
    private final Optional<String> pattern;
    private final Optional<Condition> visibleWhen;
    private final Optional<Condition> requiredWhen;
    private final Optional<String> sourceTag;

    private RunParameter(Builder builder) {
        this.name = builder.name;
        this.type = builder.type;
        this.label = builder.label;
        this.description = builder.description;
        this.required = builder.required;
        this.defaultValue = builder.defaultValue;
        this.options = builder.options;
        this.pattern = builder.pattern;
        this.visibleWhen = builder.visibleWhen;
        this.requiredWhen = builder.requiredWhen;
        this.sourceTag = builder.sourceTag;
    }

    public static Builder builder(String name, Type type) {
        return new Builder(name, type);
    }

    public static Builder string(String name) {
        return new Builder(name, Type.STRING);
    }

    public static Builder bool(String name) {
        return new Builder(name, Type.BOOLEAN);
    }

    public static Builder singleSelect(String name, List<String> options) {
        return new Builder(name, Type.SINGLE_SELECT).options(options);
    }

    public static Builder singleSelect(String name, String... options) {
        return singleSelect(name, List.of(options));
    }

    public static Builder multiSelect(String name, List<String> options) {
        return new Builder(name, Type.MULTI_SELECT).options(options);
    }

    public static Builder multiSelect(String name, String... options) {
        return multiSelect(name, List.of(options));
    }

    public static Builder stringList(String name) {
        return new Builder(name, Type.STRING_LIST);
    }

    public static Builder secret(String name) {
        return new Builder(name, Type.SECRET);
    }

    public String name() {
        return name;
    }

    public Type type() {
        return type;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    public boolean required() {
        return required;
    }

    public Optional<Object> defaultValue() {
        return defaultValue;
    }

    public List<String> options() {
        return options;
    }

    public Optional<String> pattern() {
        return pattern;
    }

    public Optional<Condition> visibleWhen() {
        return visibleWhen;
    }

    public Optional<Condition> requiredWhen() {
        return requiredWhen;
    }

    public Optional<String> sourceTag() {
        return sourceTag;
    }

    /**
     * Scoping sugar: resolves this parameter unconditionally for every Slice.
     */
    public ParameterResolver global() {
        List<RunParameter> single = List.of(this);
        return slice -> {
            Objects.requireNonNull(slice, "slice");
            return single;
        };
    }

    /**
     * Scoping sugar: resolves this parameter when the Slice has any of the given tags.
     */
    public ParameterResolver whenAnyTag(String... tags) {
        String[] copy = Objects.requireNonNull(tags, "tags").clone();
        List<RunParameter> single = List.of(this);
        return slice -> {
            Objects.requireNonNull(slice, "slice");
            return slice.hasAnyTag(copy) ? single : List.of();
        };
    }

    /**
     * Scoping sugar: resolves this parameter when any active step in the Slice matches {@code regex}.
     */
    public ParameterResolver whenStepMatches(String regex) {
        Pattern compiled = Pattern.compile(Objects.requireNonNull(regex, "regex"));
        List<RunParameter> single = List.of(this);
        return slice -> {
            Objects.requireNonNull(slice, "slice");
            return slice.hasStepMatching(compiled) ? single : List.of();
        };
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RunParameter other)) {
            return false;
        }
        return required == other.required
                && name.equals(other.name)
                && type == other.type
                && label.equals(other.label)
                && description.equals(other.description)
                && defaultValue.equals(other.defaultValue)
                && options.equals(other.options)
                && pattern.equals(other.pattern)
                && visibleWhen.equals(other.visibleWhen)
                && requiredWhen.equals(other.requiredWhen)
                && sourceTag.equals(other.sourceTag);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                name,
                type,
                label,
                description,
                required,
                defaultValue,
                options,
                pattern,
                visibleWhen,
                requiredWhen,
                sourceTag);
    }

    @Override
    public String toString() {
        return "RunParameter[name=" + name + ", type=" + type + ", required=" + required + "]";
    }

    public static final class Builder {
        private final String name;
        private final Type type;
        private String label;
        private String description = "";
        private boolean required;
        private Optional<Object> defaultValue = Optional.empty();
        private List<String> options = List.of();
        private Optional<String> pattern = Optional.empty();
        private Optional<Condition> visibleWhen = Optional.empty();
        private Optional<Condition> requiredWhen = Optional.empty();
        private Optional<String> sourceTag = Optional.empty();

        private Builder(String name, Type type) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
            if (name.isBlank()) {
                throw new IllegalArgumentException("RunParameter name must not be blank");
            }
            this.name = name;
            this.type = type;
            this.label = name;
        }

        public Builder label(String label) {
            Objects.requireNonNull(label, "label");
            if (label.isBlank()) {
                throw new IllegalArgumentException("RunParameter label must not be blank");
            }
            this.label = label;
            return this;
        }

        public Builder description(String description) {
            this.description = Objects.requireNonNull(description, "description");
            return this;
        }

        public Builder required() {
            this.required = true;
            return this;
        }

        public Builder required(boolean required) {
            this.required = required;
            return this;
        }

        public Builder defaultValue(Object defaultValue) {
            Objects.requireNonNull(defaultValue, "defaultValue");
            Object normalized = defaultValue instanceof List<?> list ? List.copyOf(list) : defaultValue;
            this.defaultValue = Optional.of(normalized);
            return this;
        }

        public Builder options(List<String> options) {
            this.options = List.copyOf(Objects.requireNonNull(options, "options"));
            return this;
        }

        public Builder options(String... options) {
            return options(List.of(Objects.requireNonNull(options, "options")));
        }

        public Builder pattern(String regex) {
            Objects.requireNonNull(regex, "regex");
            Pattern.compile(regex);
            this.pattern = Optional.of(regex);
            return this;
        }

        public Builder visibleWhen(String parameterName, String expectedValue) {
            this.visibleWhen = Optional.of(new Condition(parameterName, expectedValue));
            return this;
        }

        public Builder requiredWhen(String parameterName, String expectedValue) {
            this.requiredWhen = Optional.of(new Condition(parameterName, expectedValue));
            return this;
        }

        public Builder sourceTag(String sourceTag) {
            Objects.requireNonNull(sourceTag, "sourceTag");
            if (sourceTag.isBlank()) {
                throw new IllegalArgumentException("sourceTag must not be blank");
            }
            this.sourceTag = Optional.of(sourceTag);
            return this;
        }

        public RunParameter build() {
            return new RunParameter(this);
        }

        public ParameterResolver global() {
            return build().global();
        }

        public ParameterResolver whenAnyTag(String... tags) {
            return build().whenAnyTag(tags);
        }

        public ParameterResolver whenStepMatches(String regex) {
            return build().whenStepMatches(regex);
        }
    }
}
