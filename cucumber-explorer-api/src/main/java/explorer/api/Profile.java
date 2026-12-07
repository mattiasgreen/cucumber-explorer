package explorer.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Named bundle of default Run Parameter values configured by the consumer for one-click
 * pre-filling in the Web UI.
 */
public final class Profile {

    private final String id;
    private final String name;
    private final String description;
    private final Map<String, Object> values;

    public Profile(String id, String name, String description, Map<String, Object> values) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(values, "values");
        if (id.isBlank()) {
            throw new IllegalArgumentException("Profile id must not be blank");
        }
        if (name.isBlank()) {
            throw new IllegalArgumentException("Profile name must not be blank");
        }
        this.id = id;
        this.name = name;
        this.description = description;
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "values key");
            Object val = Objects.requireNonNull(entry.getValue(), "values entry for " + key);
            copy.put(key, val instanceof List<?> list ? List.copyOf(list) : val);
        }
        this.values = Collections.unmodifiableMap(copy);
    }

    public static Profile of(String id, String name, Map<String, Object> values) {
        return new Profile(id, name, "", values);
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public String description() {
        return description;
    }

    public Map<String, Object> values() {
        return values;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Profile other)) {
            return false;
        }
        return id.equals(other.id)
                && name.equals(other.name)
                && description.equals(other.description)
                && values.equals(other.values);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name, description, values);
    }

    @Override
    public String toString() {
        return "Profile[id=" + id + ", name=" + name + "]";
    }
}
