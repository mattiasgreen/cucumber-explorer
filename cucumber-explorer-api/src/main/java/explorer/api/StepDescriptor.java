package explorer.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable descriptor of a single Gherkin step active in a {@link SliceDescriptor}.
 */
public final class StepDescriptor {

    private final int index;
    private final boolean background;
    private final String keyword;
    private final String text;
    private final List<Map<String, String>> dataTableRows;
    private final List<List<String>> rawDataTable;
    private final Optional<String> docString;

    private StepDescriptor(Builder builder) {
        this.index = builder.index;
        this.background = builder.background;
        this.keyword = builder.keyword;
        this.text = builder.text;
        this.dataTableRows = builder.dataTableRows;
        this.rawDataTable = builder.rawDataTable;
        this.docString = builder.docString;
    }

    public static StepDescriptor of(int index, boolean background, String keyword, String text) {
        return builder(index, background, keyword, text).build();
    }

    public static Builder builder(int index, boolean background, String keyword, String text) {
        return new Builder(index, background, keyword, text);
    }

    public int index() {
        return index;
    }

    public boolean background() {
        return background;
    }

    public String keyword() {
        return keyword;
    }

    public String text() {
        return text;
    }

    public List<Map<String, String>> dataTableRows() {
        return dataTableRows;
    }

    public List<List<String>> rawDataTable() {
        return rawDataTable;
    }

    public Optional<String> docString() {
        return docString;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof StepDescriptor other)) {
            return false;
        }
        return index == other.index
                && background == other.background
                && keyword.equals(other.keyword)
                && text.equals(other.text)
                && dataTableRows.equals(other.dataTableRows)
                && rawDataTable.equals(other.rawDataTable)
                && docString.equals(other.docString);
    }

    @Override
    public int hashCode() {
        return Objects.hash(index, background, keyword, text, dataTableRows, rawDataTable, docString);
    }

    @Override
    public String toString() {
        return "StepDescriptor[index="
                + index
                + ", background="
                + background
                + ", keyword="
                + keyword
                + ", text="
                + text
                + "]";
    }

    public static final class Builder {
        private final int index;
        private final boolean background;
        private final String keyword;
        private final String text;
        private List<Map<String, String>> dataTableRows = List.of();
        private List<List<String>> rawDataTable = List.of();
        private Optional<String> docString = Optional.empty();

        private Builder(int index, boolean background, String keyword, String text) {
            if (index < 0) {
                throw new IllegalArgumentException("Step index must be >= 0");
            }
            this.index = index;
            this.background = background;
            this.keyword = Objects.requireNonNull(keyword, "keyword");
            this.text = Objects.requireNonNull(text, "text");
        }

        public Builder dataTableRows(List<Map<String, String>> rows) {
            Objects.requireNonNull(rows, "rows");
            List<Map<String, String>> copy = new ArrayList<>(rows.size());
            for (Map<String, String> row : rows) {
                Objects.requireNonNull(row, "row");
                Map<String, String> rowCopy = new LinkedHashMap<>();
                for (Map.Entry<String, String> entry : row.entrySet()) {
                    rowCopy.put(
                            Objects.requireNonNull(entry.getKey(), "row key"),
                            Objects.requireNonNull(entry.getValue(), "row value"));
                }
                copy.add(Collections.unmodifiableMap(rowCopy));
            }
            this.dataTableRows = List.copyOf(copy);
            return this;
        }

        public Builder rawDataTable(List<List<String>> raw) {
            Objects.requireNonNull(raw, "raw");
            List<List<String>> copy = new ArrayList<>(raw.size());
            for (List<String> row : raw) {
                copy.add(List.copyOf(Objects.requireNonNull(row, "raw row")));
            }
            this.rawDataTable = List.copyOf(copy);
            return this;
        }

        public Builder docString(String docString) {
            this.docString = Optional.of(Objects.requireNonNull(docString, "docString"));
            return this;
        }

        public StepDescriptor build() {
            return new StepDescriptor(this);
        }
    }
}
