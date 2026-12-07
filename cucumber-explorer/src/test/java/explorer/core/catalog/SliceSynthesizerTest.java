package explorer.core.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.api.StepDescriptor;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SliceSynthesizerTest {

    @Test
    void synthesizesPrefixSlicePreservingEffectiveTagsAndRoundTripsCleanly() {
        String source = """
                @feat
                Feature: Checkout

                  Background:
                    Given an authenticated user

                  @rule-tag
                  Rule: Cart

                    Background:
                      Given an empty cart

                    @scen
                    Scenario: Add item and pay
                      When I add "book" to cart
                      And I pay with card
                      Then the order is confirmed
                """;
        Catalog catalog = CatalogIndexer.index(List.of(new FeatureText("checkout.feature", source)));
        FeatureEntry feature = catalog.features().get(0);
        ScenarioEntry scenario = feature.scenarios().get(0);

        SliceOutcome outcome = SliceSynthesizer.synthesize(feature, scenario, 3);
        BuiltSlice built = assertInstanceOf(BuiltSlice.class, outcome);

        assertEquals("checkout.feature", built.descriptor().featureUri());
        assertEquals("Checkout", built.descriptor().featureName());
        assertEquals("Add item and pay", built.descriptor().scenarioName());
        assertEquals(List.of("@feat", "@rule-tag", "@scen"), built.descriptor().effectiveTags());
        assertEquals(3, built.descriptor().activeSteps().size());
        assertTrue(built.descriptor().activeSteps().get(0).background());
        assertTrue(built.descriptor().activeSteps().get(1).background());
        assertEquals("I add \"book\" to cart", built.descriptor().activeSteps().get(2).text());

        ScenarioEntry reparsed = assertRoundTrips(built);
        assertEquals(List.of("@feat", "@rule-tag", "@scen"), reparsed.effectiveTags());
        assertEquals(3, reparsed.steps().size());
        assertEquals("an authenticated user", reparsed.steps().get(0).text());
        assertEquals("an empty cart", reparsed.steps().get(1).text());
        assertEquals("I add \"book\" to cart", reparsed.steps().get(2).text());
    }

    @Test
    void clampsStopAtStepBeyondScenarioLengthAndRejectsInvalidInputs() {
        Catalog catalog = CatalogIndexer.index(List.of(new FeatureText(
                "clamp.feature",
                """
                Feature: Clamp
                  Scenario: Two steps
                    Given step one
                    Then step two
                """)));
        FeatureEntry feature = catalog.features().get(0);
        ScenarioEntry scenario = feature.scenarios().get(0);

        BuiltSlice clamped = assertInstanceOf(BuiltSlice.class, SliceSynthesizer.synthesize(feature, scenario, 99));
        assertEquals(2, clamped.descriptor().activeSteps().size());
        assertRoundTrips(clamped);

        SliceRejection zeroStop =
                assertInstanceOf(SliceRejection.class, SliceSynthesizer.synthesize(feature, scenario, 0));
        assertTrue(zeroStop.reason().contains("stopAtStep"));

        ScenarioEntry emptyScenario = new ScenarioEntry(0, "Empty", "", "", List.of(), List.of(), List.of());
        SliceRejection empty =
                assertInstanceOf(SliceRejection.class, SliceSynthesizer.synthesize(feature, emptyScenario, 1));
        assertTrue(empty.reason().contains("no executable steps"));
    }

    @Test
    void resolvesScenarioOutlinePlaceholdersAndOverridesAcrossStepTableAndDocString() {
        String source = """
                @outline-feat
                Feature: Transfers

                  @transfer
                  Scenario Outline: Send <amount> to <recipient>
                    Given account for <recipient>
                    When I transfer <amount> with details:
                      | to          | sum      | note      |
                      | <recipient> | <amount> | <unknown> |
                    And I send payload:
                      \"\"\"
                      {"to":"<recipient>","amount":"<amount>"}
                      \"\"\"
                    Then balance updates

                    @eu
                    Examples: EU
                      | recipient | amount |
                      | alice     | 50     |

                    @us
                    Examples: US
                      | recipient | amount |
                      | bob       | 100    |
                """;
        Catalog catalog = CatalogIndexer.index(List.of(new FeatureText("transfers.feature", source)));
        FeatureEntry feature = catalog.features().get(0);
        ScenarioEntry scenario = feature.scenarios().get(0);

        SliceOverrides overrides = new SliceOverrides(
                1,
                Map.of("amount", "$250\\USD"),
                Map.of(),
                Map.of());

        BuiltSlice built =
                assertInstanceOf(BuiltSlice.class, SliceSynthesizer.synthesize(feature, scenario, 3, overrides));

        assertEquals(List.of("@outline-feat", "@transfer", "@us"), built.descriptor().effectiveTags());
        List<StepDescriptor> steps = built.descriptor().activeSteps();
        assertEquals(3, steps.size());
        assertEquals("account for bob", steps.get(0).text());
        assertEquals("I transfer $250\\USD with details:", steps.get(1).text());
        assertEquals(
                List.of(Map.of("to", "bob", "sum", "$250\\USD", "note", "<unknown>")),
                steps.get(1).dataTableRows());
        assertEquals(Optional.of("{\"to\":\"bob\",\"amount\":\"$250\\USD\"}"), steps.get(2).docString());

        ScenarioEntry reparsed = assertRoundTrips(built);
        assertEquals(List.of("@outline-feat", "@transfer", "@us"), reparsed.effectiveTags());
        assertEquals(
                List.of(List.of("to", "sum", "note"), List.of("bob", "$250\\USD", "<unknown>")),
                reparsed.steps().get(1).rawDataTable());
        assertEquals(Optional.of("{\"to\":\"bob\",\"amount\":\"$250\\USD\"}"), reparsed.steps().get(2).docString());

        // Reject out-of-range exampleIndex
        SliceOverrides badIndex = new SliceOverrides(5, Map.of(), Map.of(), Map.of());
        SliceRejection rejected =
                assertInstanceOf(SliceRejection.class, SliceSynthesizer.synthesize(feature, scenario, 2, badIndex));
        assertTrue(rejected.reason().contains("exampleIndex"));
    }

    @Test
    void appliesDataTableOverridesIncludingRowEditsAdditionsRemovalsAndEscaping() {
        String source = """
                Feature: Tables
                  Scenario: Edit table
                    Given the following rows:
                      | key | val |
                      | k1  | v1  |
                    And another table:
                      | a |
                      | 1 |
                """;
        Catalog catalog = CatalogIndexer.index(List.of(new FeatureText("tables.feature", source)));
        FeatureEntry feature = catalog.features().get(0);
        ScenarioEntry scenario = feature.scenarios().get(0);

        List<List<String>> editedTable = List.of(
                List.of("key", "val"),
                List.of("pipe|char", "back\\slash"),
                List.of("multi\nline\r\ntext")); // jagged row -> padded with ""
        SliceOverrides overrides = new SliceOverrides(
                0,
                Map.of(),
                Map.of(1, editedTable, 2, List.of()), // step 1 edited & added row; step 2 emptied
                Map.of());

        BuiltSlice built =
                assertInstanceOf(BuiltSlice.class, SliceSynthesizer.synthesize(feature, scenario, 2, overrides));

        StepDescriptor step1 = built.descriptor().activeSteps().get(0);
        assertEquals(
                List.of(
                        Map.of("key", "pipe|char", "val", "back\\slash"),
                        Map.of("key", "multi\nline\r\ntext", "val", "")),
                step1.dataTableRows());
        assertTrue(built.descriptor().activeSteps().get(1).rawDataTable().isEmpty());

        ScenarioEntry reparsed = assertRoundTrips(built);
        assertEquals(
                List.of(
                        List.of("key", "val"),
                        List.of("pipe|char", "back\\slash"),
                        List.of("multi\nline\ntext", "")),
                reparsed.steps().get(0).rawDataTable());
        assertTrue(reparsed.steps().get(1).rawDataTable().isEmpty());
    }

    @Test
    void appliesDocStringOverridesAndEscapesDelimitersCleanly() {
        String source = """
                Feature: DocStrings
                  Scenario: DocString variants
                    Given payload one:
                      \"\"\"
                      initial
                      \"\"\"
                    And payload two:
                      \"\"\"
                      initial two
                      \"\"\"
                    And payload three:
                      \"\"\"
                      initial three
                      \"\"\"
                """;
        Catalog catalog = CatalogIndexer.index(List.of(new FeatureText("docs.feature", source)));
        FeatureEntry feature = catalog.features().get(0);
        ScenarioEntry scenario = feature.scenarios().get(0);

        String withTripleQuotes = "line1\n\"\"\"quoted\"\"\"\n\nline4";
        String withBothDelimiters = "has \"\"\" and ``` together";
        SliceOverrides overrides = new SliceOverrides(
                0,
                Map.of(),
                Map.of(),
                Map.of(1, withTripleQuotes, 2, withBothDelimiters, 3, ""));

        BuiltSlice built =
                assertInstanceOf(BuiltSlice.class, SliceSynthesizer.synthesize(feature, scenario, 3, overrides));

        ScenarioEntry reparsed = assertRoundTrips(built);
        assertEquals(Optional.of(withTripleQuotes), reparsed.steps().get(0).docString());
        assertEquals(Optional.of(withBothDelimiters), reparsed.steps().get(1).docString());
        assertEquals(Optional.of(""), reparsed.steps().get(2).docString());
    }

    @Test
    void handlesBlankFeatureAndScenarioNamesSafely() {
        FeatureEntry feature = new FeatureEntry(
                "blank.feature",
                "   ",
                "",
                List.of(),
                List.of(new ScenarioEntry(
                        0,
                        "\n",
                        "",
                        "",
                        List.of(),
                        List.of(StepDescriptor.of(1, false, "Given", "a step")),
                        List.of())));

        BuiltSlice built = assertInstanceOf(
                BuiltSlice.class, SliceSynthesizer.synthesize(feature, feature.scenarios().get(0), 1));

        ScenarioEntry reparsed = assertRoundTrips(built);
        assertEquals("Slice", reparsed.name());
        assertTrue(built.gherkinText().contains("Feature: Exploratory Slice"));
    }

    private static ScenarioEntry assertRoundTrips(BuiltSlice built) {
        Catalog reparsed = CatalogIndexer.index(List.of(new FeatureText("slice.feature", built.gherkinText())));
        assertTrue(
                reparsed.parseErrors().isEmpty(),
                () -> "Synthesized Gherkin failed to parse: " + reparsed.parseErrors() + "\n" + built.gherkinText());
        assertEquals(1, reparsed.features().size());
        assertEquals(1, reparsed.features().get(0).scenarios().size());
        return reparsed.features().get(0).scenarios().get(0);
    }
}
