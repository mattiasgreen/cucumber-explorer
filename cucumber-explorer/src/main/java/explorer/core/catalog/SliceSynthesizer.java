package explorer.core.catalog;

import explorer.api.SliceDescriptor;
import explorer.api.StepDescriptor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Functional Core in-memory {@code 1..N} Gherkin {@code Slice} synthesizer.
 * Resolves {@code Examples} placeholders, applies {@code DataTable} and {@code DocString}
 * overrides, and emits valid Gherkin {@code .feature} text preserving all {@code effectiveTags}.
 */
public final class SliceSynthesizer {

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("<([^<>]+)>");
    private static final String TRIPLE_QUOTE = "\"\"\"";
    private static final String TRIPLE_BACKTICK = "```";

    private SliceSynthesizer() {}

    public static SliceOutcome synthesize(FeatureEntry feature, ScenarioEntry scenario, int stopAtStep) {
        return synthesize(feature, scenario, stopAtStep, SliceOverrides.none());
    }

    public static SliceOutcome synthesize(
            FeatureEntry feature, ScenarioEntry scenario, int stopAtStep, SliceOverrides overrides) {
        Objects.requireNonNull(feature, "feature");
        Objects.requireNonNull(scenario, "scenario");
        Objects.requireNonNull(overrides, "overrides");

        if (scenario.steps().isEmpty()) {
            return new SliceRejection("Scenario has no executable steps");
        }
        if (stopAtStep < 1) {
            return new SliceRejection("stopAtStep must be >= 1, got " + stopAtStep);
        }
        if (!scenario.examples().isEmpty() && overrides.exampleIndex() >= scenario.examples().size()) {
            return new SliceRejection(
                    "exampleIndex " + overrides.exampleIndex() + " out of range (0.." + (scenario.examples().size() - 1) + ")");
        }

        List<String> effectiveTags = resolveEffectiveTags(scenario, overrides.exampleIndex());
        Map<String, String> placeholders = resolvePlaceholders(scenario, overrides);
        int effectiveStop = Math.min(stopAtStep, scenario.steps().size());
        List<StepDescriptor> activeSteps = buildActiveSteps(scenario.steps(), effectiveStop, placeholders, overrides);

        SliceDescriptor descriptor =
                new SliceDescriptor(feature.uri(), feature.name(), scenario.name(), effectiveTags, activeSteps);
        String gherkinText = renderGherkin(feature.name(), scenario.name(), effectiveTags, activeSteps);
        return new BuiltSlice(descriptor, gherkinText);
    }

    private static List<String> resolveEffectiveTags(ScenarioEntry scenario, int exampleIndex) {
        if (scenario.examples().isEmpty()) {
            return scenario.effectiveTags();
        }
        ExampleRow selected = scenario.examples().get(exampleIndex);
        return DataTables.mergeTags(scenario.effectiveTags(), selected.tags());
    }

    private static Map<String, String> resolvePlaceholders(ScenarioEntry scenario, SliceOverrides overrides) {
        Map<String, String> merged = new LinkedHashMap<>();
        if (!scenario.examples().isEmpty()) {
            merged.putAll(scenario.examples().get(overrides.exampleIndex()).values());
        }
        merged.putAll(overrides.exampleOverrides());
        return merged;
    }

    private static List<StepDescriptor> buildActiveSteps(
            List<StepDescriptor> allSteps,
            int effectiveStop,
            Map<String, String> placeholders,
            SliceOverrides overrides) {
        List<StepDescriptor> active = new ArrayList<>(effectiveStop);
        for (int i = 0; i < effectiveStop; i++) {
            active.add(resolveStep(allSteps.get(i), placeholders, overrides));
        }
        return List.copyOf(active);
    }

    private static StepDescriptor resolveStep(
            StepDescriptor original, Map<String, String> placeholders, SliceOverrides overrides) {
        String text = substitute(original.text(), placeholders);
        StepDescriptor.Builder builder =
                StepDescriptor.builder(original.index(), original.background(), original.keyword(), text);

        List<List<String>> baseTable = overrides.dataTableOverrides().containsKey(original.index())
                ? overrides.dataTableOverrides().get(original.index())
                : original.rawDataTable();
        if (!baseTable.isEmpty()) {
            List<List<String>> substituted = substituteTable(baseTable, placeholders);
            List<List<String>> normalized = DataTables.normalizeRows(substituted);
            if (!normalized.isEmpty()) {
                builder.rawDataTable(normalized);
                builder.dataTableRows(DataTables.toRowMaps(normalized));
            }
        }

        Optional<String> baseDocString = overrides.docStringOverrides().containsKey(original.index())
                ? Optional.of(overrides.docStringOverrides().get(original.index()))
                : original.docString();
        baseDocString.ifPresent(content -> builder.docString(substitute(content, placeholders)));

        return builder.build();
    }

    private static List<List<String>> substituteTable(
            List<List<String>> table, Map<String, String> placeholders) {
        List<List<String>> rows = new ArrayList<>(table.size());
        for (List<String> row : table) {
            List<String> cells = new ArrayList<>(row.size());
            for (String cell : row) {
                cells.add(substitute(cell, placeholders));
            }
            rows.add(List.copyOf(cells));
        }
        return List.copyOf(rows);
    }

    private static String substitute(String input, Map<String, String> placeholders) {
        if (placeholders.isEmpty() || input.indexOf('<') < 0) {
            return input;
        }
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(input);
        StringBuilder sb = new StringBuilder(input.length());
        while (matcher.find()) {
            String key = matcher.group(1);
            String replacement = placeholders.get(key);
            if (replacement != null) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String renderGherkin(
            String featureName,
            String scenarioName,
            List<String> effectiveTags,
            List<StepDescriptor> activeSteps) {
        StringBuilder sb = new StringBuilder();
        sb.append("Feature: ").append(singleLineOrDefault(featureName, "Exploratory Slice")).append("\n\n");
        if (!effectiveTags.isEmpty()) {
            sb.append("  ").append(String.join(" ", effectiveTags)).append('\n');
        }
        sb.append("  Scenario: ").append(singleLineOrDefault(scenarioName, "Slice")).append('\n');
        for (StepDescriptor step : activeSteps) {
            sb.append("    ")
                    .append(step.keyword())
                    .append(' ')
                    .append(singleLineOrDefault(step.text(), ""))
                    .append('\n');
            appendDataTable(sb, step.rawDataTable());
            step.docString().ifPresent(doc -> appendDocString(sb, doc));
        }
        return sb.toString();
    }

    private static void appendDataTable(StringBuilder sb, List<List<String>> rawTable) {
        for (List<String> row : rawTable) {
            sb.append("      |");
            for (String cell : row) {
                sb.append(' ').append(DataTables.escapeTableCell(cell)).append(" |");
            }
            sb.append('\n');
        }
    }

    private static void appendDocString(StringBuilder sb, String content) {
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        String delimiter = chooseDelimiter(normalized);
        String payload = delimiter.equals(TRIPLE_QUOTE) && normalized.contains(TRIPLE_QUOTE)
                ? normalized.replace(TRIPLE_QUOTE, "\\\"\\\"\\\"")
                : normalized;

        sb.append("      ").append(delimiter).append('\n');
        if (!payload.isEmpty()) {
            String[] lines = payload.split("\n", -1);
            for (String line : lines) {
                if (!line.isEmpty()) {
                    sb.append("      ").append(line);
                }
                sb.append('\n');
            }
        }
        sb.append("      ").append(delimiter).append('\n');
    }

    private static String chooseDelimiter(String content) {
        if (!content.contains(TRIPLE_QUOTE)) {
            return TRIPLE_QUOTE;
        }
        if (!content.contains(TRIPLE_BACKTICK)) {
            return TRIPLE_BACKTICK;
        }
        return TRIPLE_QUOTE;
    }

    private static String singleLineOrDefault(String text, String fallback) {
        String flattened = text.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ').trim();
        return flattened.isEmpty() ? fallback : flattened;
    }
}
