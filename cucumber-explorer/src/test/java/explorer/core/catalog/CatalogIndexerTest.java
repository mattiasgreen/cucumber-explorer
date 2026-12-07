package explorer.core.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.api.StepDescriptor;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CatalogIndexerTest {

    @Test
    void indexesFeatureRulesBackgroundsStepsTablesDocStringsAndExamples() {
        String gherkin = """
                @feature-tag @shared
                Feature: Order Processing
                  Processes customer orders.

                  Background:
                    Given the order service is running

                  @direct-tag @shared
                  Scenario: Create a simple order
                    Simple scenario description.
                    When I submit an order with items:
                      | sku   | qty |
                      | A-100 | 2   |
                      | B-200 | 1   |
                    And I attach a JSON payload:
                      \"\"\"json
                      {"priority": "high"}
                      \"\"\"
                    Then the order is accepted

                  @rule-tag @shared
                  Rule: Discount Rules

                    Background:
                      Given discount codes are enabled

                    @outline-tag
                    Scenario Outline: Apply <tier> discount
                      When a <tier> customer buys <item>
                      Then the discount is <pct>%

                      @vip-block @shared
                      Examples: VIP
                        | tier | item  | pct |
                        | gold | book  | 20  |
                        | plat | phone | 30  |

                      @std-block
                      Examples: Standard
                        | tier   | item | pct |
                        | silver | pen  | 10  |
                """;

        Catalog catalog = CatalogIndexer.index(List.of(new FeatureText("classpath:orders.feature", gherkin)));

        assertTrue(catalog.parseErrors().isEmpty());
        assertEquals(1, catalog.features().size());

        FeatureEntry feature = catalog.findFeature("classpath:orders.feature").orElseThrow();
        assertEquals("Order Processing", feature.name());
        assertEquals("Processes customer orders.", feature.description());
        assertEquals(List.of("@feature-tag", "@shared"), feature.tags());
        assertEquals(2, feature.scenarios().size());

        // Scenario 0: top-level scenario with Feature Background + DataTable + DocString
        ScenarioEntry simple = feature.findScenario(0).orElseThrow();
        assertEquals("Create a simple order", simple.name());
        assertEquals("Simple scenario description.", simple.description());
        assertEquals("", simple.ruleName());
        assertEquals(List.of("@feature-tag", "@shared", "@direct-tag"), simple.effectiveTags());
        assertTrue(simple.examples().isEmpty());
        assertEquals(4, simple.steps().size());

        StepDescriptor s1 = simple.steps().get(0);
        assertEquals(1, s1.index());
        assertTrue(s1.background());
        assertEquals("Given", s1.keyword());
        assertEquals("the order service is running", s1.text());

        StepDescriptor s2 = simple.steps().get(1);
        assertEquals(2, s2.index());
        assertFalse(s2.background());
        assertEquals("When", s2.keyword());
        assertEquals(
                List.of(List.of("sku", "qty"), List.of("A-100", "2"), List.of("B-200", "1")),
                s2.rawDataTable());
        assertEquals(
                List.of(Map.of("sku", "A-100", "qty", "2"), Map.of("sku", "B-200", "qty", "1")),
                s2.dataTableRows());

        StepDescriptor s3 = simple.steps().get(2);
        assertEquals(3, s3.index());
        assertFalse(s3.background());
        assertEquals("And", s3.keyword());
        assertEquals(Optional.of("{\"priority\": \"high\"}"), s3.docString());

        StepDescriptor s4 = simple.steps().get(3);
        assertEquals(4, s4.index());
        assertFalse(s4.background());
        assertEquals("Then", s4.keyword());

        // Scenario 1: inside Rule with Feature Background + Rule Background + Scenario Outline
        ScenarioEntry outline = feature.findScenario(1).orElseThrow();
        assertEquals("Apply <tier> discount", outline.name());
        assertEquals("Discount Rules", outline.ruleName());
        assertEquals(List.of("@feature-tag", "@shared", "@rule-tag", "@outline-tag"), outline.effectiveTags());
        assertEquals(4, outline.steps().size());
        assertEquals(1, outline.steps().get(0).index());
        assertTrue(outline.steps().get(0).background());
        assertEquals("the order service is running", outline.steps().get(0).text());
        assertEquals(2, outline.steps().get(1).index());
        assertTrue(outline.steps().get(1).background());
        assertEquals("discount codes are enabled", outline.steps().get(1).text());
        assertEquals(3, outline.steps().get(2).index());
        assertFalse(outline.steps().get(2).background());
        assertEquals(4, outline.steps().get(3).index());
        assertFalse(outline.steps().get(3).background());

        assertEquals(3, outline.examples().size());
        assertEquals(0, outline.examples().get(0).index());
        assertEquals(List.of("@vip-block", "@shared"), outline.examples().get(0).tags());
        assertEquals(Map.of("tier", "gold", "item", "book", "pct", "20"), outline.examples().get(0).values());
        assertEquals(2, outline.examples().get(2).index());
        assertEquals(List.of("@std-block"), outline.examples().get(2).tags());
        assertEquals(Map.of("tier", "silver", "item", "pen", "pct", "10"), outline.examples().get(2).values());
    }

    @Test
    void isolatesSyntaxErrorsWithoutFailingValidFeatures() {
        FeatureText broken = new FeatureText(
                "classpath:broken.feature",
                "Feature: Broken\n  Scenario: Bad\n    Given ok\n    | a | b |\n    | only-one-cell |\n");
        FeatureText valid = new FeatureText(
                "classpath:good.feature",
                """
                Feature: Good Feature
                  Scenario: Works
                    Given something works
                """);

        Catalog catalog = CatalogIndexer.index(List.of(broken, valid));

        assertEquals(1, catalog.features().size());
        assertTrue(catalog.findFeature("classpath:good.feature").isPresent());
        assertTrue(catalog.findFeature("classpath:missing.feature").isEmpty());
        assertTrue(catalog.features().get(0).findScenario(99).isEmpty());

        assertFalse(catalog.parseErrors().isEmpty());
        CatalogParseError error = catalog.parseErrors().get(0);
        assertEquals("classpath:broken.feature", error.uri());
        assertTrue(error.line() > 0);
        assertTrue(error.column() >= 0);
        assertFalse(error.message().isBlank());
    }

    @Test
    void ignoresEmptyAndCommentOnlyFeaturesWithoutErrors() {
        Catalog catalog = CatalogIndexer.index(List.of(
                new FeatureText("empty.feature", ""),
                new FeatureText("comments.feature", "# just a comment\n")));

        assertTrue(catalog.features().isEmpty());
        assertTrue(catalog.parseErrors().isEmpty());
    }

    @Test
    void handlesSingleRowDataTableAndEmptyExamplesBlock() {
        String gherkin = """
                Feature: Edge Cases
                  Scenario Outline: Single row table
                    Given items:
                      | onlyHeader |
                    Examples: Empty headerless block
                """;

        Catalog catalog = CatalogIndexer.index(List.of(new FeatureText("edge.feature", gherkin)));

        assertTrue(catalog.parseErrors().isEmpty());
        ScenarioEntry scenario = catalog.features().get(0).scenarios().get(0);
        assertEquals(List.of(List.of("onlyHeader")), scenario.steps().get(0).rawDataTable());
        assertTrue(scenario.steps().get(0).dataTableRows().isEmpty());
        assertTrue(scenario.examples().isEmpty());
    }

    @Test
    void validatesDomainRecordInvariants() {
        assertThrows(IllegalArgumentException.class, () -> new FeatureText("   ", "Feature: X"));
        assertThrows(IllegalArgumentException.class, () -> new CatalogParseError("a.feature", -1, 0, "err"));
        assertThrows(IllegalArgumentException.class, () -> new CatalogParseError("a.feature", 1, -1, "err"));
        assertThrows(IllegalArgumentException.class, () -> new ExampleRow(-1, List.of(), Map.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ScenarioEntry(-1, "n", "", "", List.of(), List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new SliceOverrides(-1, Map.of(), Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new SliceRejection("   "));
    }

    @Test
    void dataTablesHandlesEmptyHeaderAndShortRows() {
        assertTrue(DataTables.toRowMaps(List.of(List.of(), List.of("a"))).isEmpty());
        assertEquals(
                List.of(Map.of("h1", "v1", "h2", "")),
                DataTables.toRowMaps(List.of(List.of("h1", "h2"), List.of("v1"))));
        assertTrue(DataTables.normalizeRows(List.of(List.of(), List.of())).isEmpty());
    }
}
