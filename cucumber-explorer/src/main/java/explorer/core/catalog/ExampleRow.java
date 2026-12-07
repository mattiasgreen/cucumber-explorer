package explorer.core.catalog;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Single row from a {@code Scenario Outline} {@code Examples} table, preserving column order
 * and any tags declared on its enclosing {@code Examples} block.
 */
public record ExampleRow(int index, List<String> tags, Map<String, String> values) {

    public ExampleRow {
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0");
        }
        tags = List.copyOf(Objects.requireNonNull(tags, "tags"));
        Objects.requireNonNull(values, "values");
        Map<String, String> copy = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            copy.put(
                    Objects.requireNonNull(entry.getKey(), "example column"),
                    Objects.requireNonNull(entry.getValue(), "example value"));
        }
        values = Collections.unmodifiableMap(copy);
    }
}
