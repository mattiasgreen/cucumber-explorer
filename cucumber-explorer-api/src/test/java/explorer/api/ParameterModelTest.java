package explorer.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.PatternSyntaxException;
import org.junit.jupiter.api.Test;

class ParameterModelTest {

    @Test
    void secretMasksToStringAndRevealsInnerValue() {
        Secret<String> secret = new Secret<>("ghp_topsecret123");
        assertEquals("[REDACTED]", secret.toString());
        assertFalse(secret.toString().contains("ghp_topsecret123"));
        assertEquals("ghp_topsecret123", secret.reveal());
        assertThrows(NullPointerException.class, () -> new Secret<>(null));
    }

    @Test
    void artifactValidatesInputs() {
        Artifact.Value val = new Artifact.Value("Order ID", "ORD-123");
        assertEquals("Order ID", val.label());
        assertEquals("ORD-123", val.value());

        Artifact.Link link = new Artifact.Link("Admin UI", "https://example.invalid/ord-123");
        assertEquals("Admin UI", link.label());
        assertEquals("https://example.invalid/ord-123", link.url());

        assertThrows(IllegalArgumentException.class, () -> new Artifact.Value("  ", "v"));
        assertThrows(IllegalArgumentException.class, () -> new Artifact.Link("L", " "));
    }

    @Test
    void runParameterSupportsAllSixTypesAndDeclarativeConditions() {
        RunParameter str = RunParameter.string("customerEmail")
                .label("Customer Email")
                .description("Email address for created account")
                .required()
                .defaultValue("tester@example.invalid")
                .pattern("^[^@]+@[^@]+$")
                .visibleWhen("mode", "custom")
                .requiredWhen("mode", "custom")
                .sourceTag("@account")
                .build();

        assertEquals(RunParameter.Type.STRING, str.type());
        assertEquals("customerEmail", str.name());
        assertEquals("Customer Email", str.label());
        assertEquals("Email address for created account", str.description());
        assertTrue(str.required());
        assertEquals(Optional.of("tester@example.invalid"), str.defaultValue());
        assertEquals(Optional.of("^[^@]+@[^@]+$"), str.pattern());
        assertEquals(Optional.of(new RunParameter.Condition("mode", "custom")), str.visibleWhen());
        assertEquals(Optional.of(new RunParameter.Condition("mode", "custom")), str.requiredWhen());
        assertEquals(Optional.of("@account"), str.sourceTag());

        RunParameter bool = RunParameter.bool("skipVerify").defaultValue(false).build();
        assertEquals(RunParameter.Type.BOOLEAN, bool.type());
        assertEquals("skipVerify", bool.label());

        RunParameter single = RunParameter.singleSelect("tier", "FREE", "PRO").build();
        assertEquals(RunParameter.Type.SINGLE_SELECT, single.type());
        assertEquals(List.of("FREE", "PRO"), single.options());

        RunParameter multi = RunParameter.multiSelect("flags", List.of("A", "B")).build();
        assertEquals(RunParameter.Type.MULTI_SELECT, multi.type());
        assertEquals(List.of("A", "B"), multi.options());

        RunParameter list = RunParameter.stringList("skus").defaultValue(List.of("SKU-1")).build();
        assertEquals(RunParameter.Type.STRING_LIST, list.type());
        assertEquals(Optional.of(List.of("SKU-1")), list.defaultValue());

        RunParameter secret = RunParameter.secret("apiKey").required().build();
        assertEquals(RunParameter.Type.SECRET, secret.type());

        assertThrows(PatternSyntaxException.class, () -> RunParameter.string("bad").pattern("[unclosed"));
        assertThrows(IllegalArgumentException.class, () -> RunParameter.string(" "));
    }

    @Test
    void sliceDescriptorAndParameterResolverScopingSugarMatchTagsAndSteps() {
        StepDescriptor step0 = StepDescriptor.builder(0, true, "Given", "the WireMock stub is running")
                .docString("{\"status\":\"ok\"}")
                .build();
        StepDescriptor step1 = StepDescriptor.builder(1, false, "When", "the user creates order ORD-1")
                .dataTableRows(List.of(Map.of("sku", "BOOK-1", "qty", "2")))
                .rawDataTable(List.of(List.of("sku", "qty"), List.of("BOOK-1", "2")))
                .build();

        SliceDescriptor slice = new SliceDescriptor(
                "classpath:features/orders.feature",
                "Orders",
                "Create order",
                List.of("@orders", "@wiremock"),
                List.of(step0, step1));

        assertTrue(slice.hasAnyTag("@wiremock"));
        assertTrue(slice.hasAnyTag("wiremock"));
        assertFalse(slice.hasAnyTag("@payments"));
        assertTrue(slice.hasStepMatching("WireMock"));
        assertEquals(List.of(step1), slice.stepsMatching("creates order ORD-\\d+"));
        assertEquals(Optional.of("{\"status\":\"ok\"}"), step0.docString());
        assertEquals(1, step1.dataTableRows().size());
        assertEquals(2, step1.rawDataTable().size());

        ParameterResolver global = RunParameter.string("env").global();
        ParameterResolver tagScoped = RunParameter.string("wiremock.delayMs").whenAnyTag("@wiremock", "@stub");
        ParameterResolver unmatchedTag = RunParameter.string("payment.card").whenAnyTag("@payments");
        ParameterResolver stepScoped = RunParameter.string("order.prefix").whenStepMatches("creates order");
        ParameterResolver unmatchedStep = RunParameter.string("shipping.carrier").whenStepMatches("ships package");

        assertEquals(1, global.resolve(slice).size());
        assertEquals(1, tagScoped.resolve(slice).size());
        assertEquals(0, unmatchedTag.resolve(slice).size());
        assertEquals(1, stepScoped.resolve(slice).size());
        assertEquals(0, unmatchedStep.resolve(slice).size());
    }

    @Test
    void profileDefensivelyCopiesValuesAndValidatorContractWorks() {
        List<String> mutableList = new ArrayList<>(List.of("A"));
        Map<String, Object> mutableValues = new HashMap<>();
        mutableValues.put("env", "dev");
        mutableValues.put("flags", mutableList);

        Profile profile = new Profile("local-dev", "Local Dev", "Default local profile", mutableValues);
        mutableValues.put("env", "mutated");
        mutableList.add("B");

        assertEquals("dev", profile.values().get("env"));
        assertEquals(List.of("A"), profile.values().get("flags"));
        assertThrows(IllegalArgumentException.class, () -> Profile.of(" ", "Name", Map.of()));

        ParameterValidator validator = (slice, values) ->
                values.containsKey("env") ? Map.of() : Map.of("env", "env is required");
        SliceDescriptor emptySlice = new SliceDescriptor("f.feature", "F", "S", List.of(), List.of());
        assertEquals(Map.of(), validator.validate(emptySlice, profile.values()));
        assertEquals(Map.of("env", "env is required"), validator.validate(emptySlice, Map.of()));
    }
}
