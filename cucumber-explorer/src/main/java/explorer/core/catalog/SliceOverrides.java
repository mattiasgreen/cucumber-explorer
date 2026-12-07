package explorer.core.catalog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable inline overrides applied when synthesizing a {@link BuiltSlice} from a scenario:
 * selected {@code Examples} row index, inline example column overrides, per-step {@code DataTable}
 * replacements (keyed by 1-based step index), and per-step {@code DocString} replacements.
 */
public record SliceOverrides(
        int exampleIndex,
        Map<String, String> exampleOverrides,
        Map<Integer, List<List<String>>> dataTableOverrides,
        Map<Integer, String> docStringOverrides) {

    private static final SliceOverrides NONE = new SliceOverrides(0, Map.of(), Map.of(), Map.of());

    public SliceOverrides {
        if (exampleIndex < 0) {
            throw new IllegalArgumentException("exampleIndex must be >= 0");
        }
        exampleOverrides =
                Collections.unmodifiableMap(copyStringMap(Objects.requireNonNull(exampleOverrides, "exampleOverrides")));
        dataTableOverrides =
                Collections.unmodifiableMap(copyTableMap(Objects.requireNonNull(dataTableOverrides, "dataTableOverrides")));
        docStringOverrides = Collections.unmodifiableMap(
                copyIntStringMap(Objects.requireNonNull(docStringOverrides, "docStringOverrides")));
    }

    public static SliceOverrides none() {
        return NONE;
    }

    private static Map<String, String> copyStringMap(Map<String, String> source) {
        Map<String, String> copy = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : source.entrySet()) {
            copy.put(
                    Objects.requireNonNull(entry.getKey(), "override key"),
                    Objects.requireNonNull(entry.getValue(), "override value"));
        }
        return copy;
    }

    private static Map<Integer, String> copyIntStringMap(Map<Integer, String> source) {
        Map<Integer, String> copy = new LinkedHashMap<>();
        for (Map.Entry<Integer, String> entry : source.entrySet()) {
            copy.put(
                    Objects.requireNonNull(entry.getKey(), "step index"),
                    Objects.requireNonNull(entry.getValue(), "docString override"));
        }
        return copy;
    }

    private static Map<Integer, List<List<String>>> copyTableMap(Map<Integer, List<List<String>>> source) {
        Map<Integer, List<List<String>>> copy = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<List<String>>> entry : source.entrySet()) {
            Integer stepIndex = Objects.requireNonNull(entry.getKey(), "step index");
            List<List<String>> rows = Objects.requireNonNull(entry.getValue(), "table override");
            List<List<String>> rowsCopy = new ArrayList<>(rows.size());
            for (List<String> row : rows) {
                rowsCopy.add(List.copyOf(Objects.requireNonNull(row, "table row")));
            }
            copy.put(stepIndex, List.copyOf(rowsCopy));
        }
        return copy;
    }
}
