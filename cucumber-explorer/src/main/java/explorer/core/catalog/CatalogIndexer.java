package explorer.core.catalog;

import explorer.api.StepDescriptor;
import io.cucumber.gherkin.GherkinParser;
import io.cucumber.messages.types.Background;
import io.cucumber.messages.types.DataTable;
import io.cucumber.messages.types.DocString;
import io.cucumber.messages.types.Envelope;
import io.cucumber.messages.types.Examples;
import io.cucumber.messages.types.Feature;
import io.cucumber.messages.types.FeatureChild;
import io.cucumber.messages.types.GherkinDocument;
import io.cucumber.messages.types.Location;
import io.cucumber.messages.types.ParseError;
import io.cucumber.messages.types.Rule;
import io.cucumber.messages.types.RuleChild;
import io.cucumber.messages.types.Scenario;
import io.cucumber.messages.types.Source;
import io.cucumber.messages.types.SourceMediaType;
import io.cucumber.messages.types.Step;
import io.cucumber.messages.types.TableCell;
import io.cucumber.messages.types.TableRow;
import io.cucumber.messages.types.Tag;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure Functional Core Gherkin {@link Catalog} indexer powered by in-memory {@link GherkinParser}.
 */
public final class CatalogIndexer {

    private CatalogIndexer() {}

    public static Catalog index(List<FeatureText> sources) {
        Objects.requireNonNull(sources, "sources");
        GherkinParser parser = GherkinParser.builder()
                .includeSource(false)
                .includeGherkinDocument(true)
                .includePickles(false)
                .build();

        List<FeatureEntry> features = new ArrayList<>();
        List<CatalogParseError> parseErrors = new ArrayList<>();
        for (FeatureText source : sources) {
            Objects.requireNonNull(source, "source");
            parseSource(parser, source, features, parseErrors);
        }
        return new Catalog(features, parseErrors);
    }

    private static void parseSource(
            GherkinParser parser,
            FeatureText source,
            List<FeatureEntry> features,
            List<CatalogParseError> parseErrors) {
        Envelope input = Envelope.of(
                new Source(source.uri(), source.content(), SourceMediaType.TEXT_X_CUCUMBER_GHERKIN_PLAIN));
        List<Envelope> envelopes = parser.parse(input).toList();
        for (Envelope envelope : envelopes) {
            envelope.getParseError().ifPresent(err -> parseErrors.add(toParseError(source.uri(), err)));
            envelope.getGherkinDocument()
                    .flatMap(GherkinDocument::getFeature)
                    .ifPresent(feature -> features.add(toFeatureEntry(source.uri(), feature)));
        }
    }

    private static CatalogParseError toParseError(String fallbackUri, ParseError error) {
        String uri = error.getSource().getUri().orElse(fallbackUri);
        Optional<Location> location = error.getSource().getLocation();
        int line = location.map(loc -> Math.max(0, loc.getLine().intValue())).orElse(0);
        int column = location.flatMap(Location::getColumn)
                .map(col -> Math.max(0, col.intValue()))
                .orElse(0);
        return new CatalogParseError(uri, line, column, error.getMessage());
    }

    private static FeatureEntry toFeatureEntry(String uri, Feature feature) {
        List<String> featureTags = extractTags(feature.getTags());
        List<Step> featureBackground = List.of();
        List<ScenarioEntry> scenarios = new ArrayList<>();

        for (FeatureChild child : feature.getChildren()) {
            Optional<Background> bg = child.getBackground();
            if (bg.isPresent()) {
                featureBackground = bg.get().getSteps();
            } else if (child.getScenario().isPresent()) {
                addScenario(scenarios, "", featureTags, featureBackground, List.of(), child.getScenario().get());
            } else if (child.getRule().isPresent()) {
                indexRule(child.getRule().get(), featureTags, featureBackground, scenarios);
            }
        }
        return new FeatureEntry(uri, feature.getName(), feature.getDescription().trim(), featureTags, scenarios);
    }

    private static void indexRule(
            Rule rule, List<String> featureTags, List<Step> featureBackground, List<ScenarioEntry> scenarios) {
        List<String> ruleTags = DataTables.mergeTags(featureTags, extractTags(rule.getTags()));
        List<Step> ruleBackground = List.of();
        for (RuleChild child : rule.getChildren()) {
            Optional<Background> bg = child.getBackground();
            if (bg.isPresent()) {
                ruleBackground = bg.get().getSteps();
            } else if (child.getScenario().isPresent()) {
                addScenario(
                        scenarios,
                        rule.getName(),
                        ruleTags,
                        featureBackground,
                        ruleBackground,
                        child.getScenario().get());
            }
        }
    }

    private static void addScenario(
            List<ScenarioEntry> scenarios,
            String ruleName,
            List<String> parentTags,
            List<Step> featureBackground,
            List<Step> ruleBackground,
            Scenario scenario) {
        List<String> effectiveTags = DataTables.mergeTags(parentTags, extractTags(scenario.getTags()));
        List<StepDescriptor> steps = numberSteps(featureBackground, ruleBackground, scenario.getSteps());
        List<ExampleRow> examples = extractExamples(scenario.getExamples());
        scenarios.add(new ScenarioEntry(
                scenarios.size(),
                scenario.getName(),
                scenario.getDescription().trim(),
                ruleName,
                effectiveTags,
                steps,
                examples));
    }

    private static List<StepDescriptor> numberSteps(
            List<Step> featureBackground, List<Step> ruleBackground, List<Step> scenarioSteps) {
        List<StepDescriptor> result = new ArrayList<>(
                featureBackground.size() + ruleBackground.size() + scenarioSteps.size());
        appendSteps(result, featureBackground, true);
        appendSteps(result, ruleBackground, true);
        appendSteps(result, scenarioSteps, false);
        return List.copyOf(result);
    }

    private static void appendSteps(List<StepDescriptor> target, List<Step> steps, boolean background) {
        for (Step step : steps) {
            int unifiedIndex = target.size() + 1;
            target.add(toStepDescriptor(unifiedIndex, background, step));
        }
    }

    private static StepDescriptor toStepDescriptor(int index, boolean background, Step step) {
        StepDescriptor.Builder builder =
                StepDescriptor.builder(index, background, step.getKeyword().trim(), step.getText());
        Optional<DataTable> dataTable = step.getDataTable();
        if (dataTable.isPresent()) {
            List<List<String>> raw = extractRawTable(dataTable.get());
            builder.rawDataTable(raw);
            builder.dataTableRows(DataTables.toRowMaps(raw));
        }
        Optional<DocString> docString = step.getDocString();
        docString.ifPresent(ds -> builder.docString(ds.getContent()));
        return builder.build();
    }

    private static List<List<String>> extractRawTable(DataTable dataTable) {
        List<TableRow> rows = dataTable.getRows();
        List<List<String>> raw = new ArrayList<>(rows.size());
        for (TableRow row : rows) {
            raw.add(row.getCells().stream().map(TableCell::getValue).toList());
        }
        return List.copyOf(raw);
    }

    private static List<ExampleRow> extractExamples(List<Examples> examplesBlocks) {
        List<ExampleRow> rows = new ArrayList<>();
        for (Examples block : examplesBlocks) {
            Optional<TableRow> headerOpt = block.getTableHeader();
            if (headerOpt.isEmpty()) {
                continue;
            }
            List<String> blockTags = extractTags(block.getTags());
            List<String> headers =
                    headerOpt.get().getCells().stream().map(TableCell::getValue).toList();
            for (TableRow bodyRow : block.getTableBody()) {
                rows.add(toExampleRow(rows.size(), blockTags, headers, bodyRow.getCells()));
            }
        }
        return List.copyOf(rows);
    }

    private static ExampleRow toExampleRow(
            int index, List<String> blockTags, List<String> headers, List<TableCell> cells) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int col = 0; col < headers.size(); col++) {
            String cellValue = col < cells.size() ? cells.get(col).getValue() : "";
            values.put(headers.get(col), cellValue);
        }
        return new ExampleRow(index, blockTags, Collections.unmodifiableMap(values));
    }

    private static List<String> extractTags(List<Tag> tags) {
        Set<String> names = new LinkedHashSet<>();
        for (Tag tag : tags) {
            names.add(tag.getName());
        }
        return List.copyOf(names);
    }
}
