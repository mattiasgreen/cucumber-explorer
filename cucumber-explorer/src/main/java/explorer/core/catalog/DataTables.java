package explorer.core.catalog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure package-private helpers shared between {@link CatalogIndexer} and {@link SliceSynthesizer}.
 */
final class DataTables {

    private DataTables() {}

    static List<Map<String, String>> toRowMaps(List<List<String>> rawTable) {
        if (rawTable.size() < 2) {
            return List.of();
        }
        List<String> headers = rawTable.get(0);
        if (headers.isEmpty()) {
            return List.of();
        }
        List<Map<String, String>> rows = new ArrayList<>(rawTable.size() - 1);
        for (int rowIndex = 1; rowIndex < rawTable.size(); rowIndex++) {
            List<String> cells = rawTable.get(rowIndex);
            Map<String, String> rowMap = new LinkedHashMap<>();
            for (int col = 0; col < headers.size(); col++) {
                String value = col < cells.size() ? cells.get(col) : "";
                rowMap.put(headers.get(col), value);
            }
            rows.add(Collections.unmodifiableMap(rowMap));
        }
        return List.copyOf(rows);
    }

    static List<List<String>> normalizeRows(List<List<String>> rawTable) {
        int maxColumns = 0;
        for (List<String> row : rawTable) {
            if (row.size() > maxColumns) {
                maxColumns = row.size();
            }
        }
        if (maxColumns == 0) {
            return List.of();
        }
        List<List<String>> normalized = new ArrayList<>(rawTable.size());
        for (List<String> row : rawTable) {
            List<String> padded = new ArrayList<>(maxColumns);
            for (int col = 0; col < maxColumns; col++) {
                padded.add(col < row.size() ? row.get(col) : "");
            }
            normalized.add(List.copyOf(padded));
        }
        return List.copyOf(normalized);
    }

    static List<String> mergeTags(List<String> first, List<String> second) {
        Set<String> merged = new LinkedHashSet<>(first);
        merged.addAll(second);
        return List.copyOf(merged);
    }

    static String escapeTableCell(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == '\\') {
                sb.append("\\\\");
            } else if (ch == '|') {
                sb.append("\\|");
            } else if (ch == '\n') {
                sb.append("\\n");
            } else if (ch != '\r') {
                sb.append(ch);
            }
        }
        return sb.toString();
    }
}
