package explorer.core.param;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.api.ParameterResolver;
import explorer.api.ParameterValidator;
import explorer.api.Profile;
import explorer.api.RunContext;
import explorer.api.RunParameter;
import explorer.api.Secret;
import explorer.api.SliceDescriptor;
import explorer.api.StepDescriptor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ParameterEngineTest {

    private static SliceDescriptor sliceWithSteps(List<String> tags, StepDescriptor... steps) {
        return new SliceDescriptor(
                "features/mortgage.feature",
                "Mortgage Application",
                "Joint mortgage approval",
                tags,
                List.of(steps));
    }

    @Test
    void sliceBoundaryActivationResolvesStepAndTagScopedParametersAndDeduplicatesFirstWins() {
        StepDescriptor step1 = StepDescriptor.of(1, false, "Given ", "an existing customer");
        StepDescriptor step2 = StepDescriptor.of(2, false, "And ", "a property valuation is completed");
        StepDescriptor step3 = StepDescriptor.of(3, false, "When ", "the primary applicant submits income");
        StepDescriptor step4 = StepDescriptor.of(4, false, "And ", "credit bureau check succeeds");
        StepDescriptor step5 = StepDescriptor.of(5, false, "And ", "the spouse co-applicant signs the form");

        ParameterResolver globalEnv = RunParameter.singleSelect("environment", "DEV", "STAGE")
                .label("Environment")
                .defaultValue("DEV")
                .sourceTag("global")
                .global();
        ParameterResolver duplicateEnv = RunParameter.string("environment")
                .label("Duplicate Should Lose")
                .defaultValue("IGNORED")
                .global();
        ParameterResolver tagScoped = RunParameter.string("region")
                .label("Region")
                .sourceTag("@mortgage")
                .whenAnyTag("mortgage");
        ParameterResolver spouseResolver = RunParameter.string("spouseCustomerId")
                .label("Spouse Customer ID")
                .description("ID of the co-applicant")
                .required()
                .sourceTag("step:spouse")
                .whenStepMatches("spouse co-applicant");

        List<ParameterResolver> resolvers = List.of(globalEnv, duplicateEnv, tagScoped, spouseResolver);

        // Slice 1..4: spouse step not yet active
        SliceDescriptor slice4 = sliceWithSteps(List.of("@mortgage"), step1, step2, step3, step4);
        ParameterProjection proj4 = ParameterEngine.resolveAndProject(slice4, resolvers, Map.of());
        assertEquals(
                List.of("environment", "region"),
                proj4.parameters().stream().map(ProjectedParameter::name).toList());
        assertEquals("Environment", proj4.parameters().get(0).label());
        assertEquals(RunParameter.Type.SINGLE_SELECT, proj4.parameters().get(0).type());
        assertEquals("global", proj4.parameters().get(0).sourceTag());
        assertEquals("@mortgage", proj4.parameters().get(1).sourceTag());
        assertEquals("DEV", proj4.effectiveValues().get("environment"));

        // Slice 1..5: spouse step activates spouseCustomerId
        SliceDescriptor slice5 = sliceWithSteps(List.of("@mortgage"), step1, step2, step3, step4, step5);
        ParameterProjection proj5 = ParameterEngine.resolveAndProject(slice5, resolvers, Map.of());
        assertEquals(
                List.of("environment", "region", "spouseCustomerId"),
                proj5.parameters().stream().map(ProjectedParameter::name).toList());
        ProjectedParameter spouseParam = proj5.parameters().get(2);
        assertEquals(ParameterVisibility.REQUIRED, spouseParam.visibility());
        assertEquals("ID of the co-applicant", spouseParam.description());
        assertEquals("step:spouse", spouseParam.sourceTag());
    }

    @Test
    void dynamicDataTableRowResolverAdaptsToRowAdditionsAndRemovals() {
        ParameterResolver participantResolver = slice -> {
            List<RunParameter> params = new ArrayList<>();
            for (StepDescriptor step : slice.stepsMatching("the following applicants exist")) {
                for (Map<String, String> row : step.dataTableRows()) {
                    String role = row.get("role");
                    params.add(RunParameter.string("applicant." + role + ".ssn")
                            .label("SSN for " + role)
                            .required()
                            .sourceTag("dataTable:" + role)
                            .build());
                }
            }
            return params;
        };

        StepDescriptor twoRows = StepDescriptor.builder(1, false, "Given ", "the following applicants exist")
                .dataTableRows(List.of(Map.of("role", "primary"), Map.of("role", "co_applicant")))
                .build();
        ParameterProjection projTwo = ParameterEngine.resolveAndProject(
                sliceWithSteps(List.of(), twoRows), List.of(participantResolver), Map.of());
        assertEquals(
                List.of("applicant.primary.ssn", "applicant.co_applicant.ssn"),
                projTwo.parameters().stream().map(ProjectedParameter::name).toList());

        // Add a third row
        StepDescriptor threeRows = StepDescriptor.builder(1, false, "Given ", "the following applicants exist")
                .dataTableRows(List.of(
                        Map.of("role", "primary"),
                        Map.of("role", "co_applicant"),
                        Map.of("role", "guarantor")))
                .build();
        ParameterProjection projThree = ParameterEngine.resolveAndProject(
                sliceWithSteps(List.of(), threeRows), List.of(participantResolver), Map.of());
        assertEquals(
                List.of("applicant.primary.ssn", "applicant.co_applicant.ssn", "applicant.guarantor.ssn"),
                projThree.parameters().stream().map(ProjectedParameter::name).toList());

        // Remove down to one row
        StepDescriptor oneRow = StepDescriptor.builder(1, false, "Given ", "the following applicants exist")
                .dataTableRows(List.of(Map.of("role", "primary")))
                .build();
        ParameterProjection projOne = ParameterEngine.resolveAndProject(
                sliceWithSteps(List.of(), oneRow), List.of(participantResolver), Map.of());
        assertEquals(
                List.of("applicant.primary.ssn"),
                projOne.parameters().stream().map(ProjectedParameter::name).toList());
    }

    @Test
    void conditionalVisibilityAndRequiredWhenTransitionsAcrossTypes() {
        List<ParameterResolver> resolvers = List.of(
                RunParameter.singleSelect("applicantType", "SINGLE", "JOINT")
                        .defaultValue("SINGLE")
                        .global(),
                RunParameter.bool("expedite").defaultValue(false).global(),
                RunParameter.multiSelect("addons", "INSURANCE", "BROKER")
                        .defaultValue(List.of("INSURANCE"))
                        .global(),
                RunParameter.string("spouseName")
                        .visibleWhen("applicantType", "JOINT")
                        .required()
                        .global(),
                RunParameter.string("expediteReason")
                        .visibleWhen("expedite", "true")
                        .requiredWhen("expedite", "true")
                        .global(),
                RunParameter.string("brokerCode")
                        .visibleWhen("addons", "BROKER")
                        .global(),
                RunParameter.string("priorityNote")
                        .requiredWhen("applicantType", "JOINT")
                        .global(),
                RunParameter.secret("apiSecret").defaultValue("super-secret").global(),
                RunParameter.string("secretDependent")
                        .visibleWhen("apiSecret", "super-secret")
                        .global());

        SliceDescriptor slice = sliceWithSteps(List.of());

        // Defaults: SINGLE, expedite=false, addons=[INSURANCE]
        ParameterProjection initial = ParameterEngine.resolveAndProject(slice, resolvers, Map.of());
        Map<String, ParameterVisibility> vis1 = visibilityMap(initial);
        assertEquals(ParameterVisibility.HIDDEN, vis1.get("spouseName"));
        assertEquals(ParameterVisibility.HIDDEN, vis1.get("expediteReason"));
        assertEquals(ParameterVisibility.HIDDEN, vis1.get("brokerCode"));
        assertEquals(ParameterVisibility.OPTIONAL, vis1.get("priorityNote"));
        // Secret condition must never reveal/match
        assertEquals(ParameterVisibility.HIDDEN, vis1.get("secretDependent"));

        // Toggle values: JOINT, expedite="TRUE", addons=[INSURANCE, BROKER]
        ParameterProjection toggled = ParameterEngine.resolveAndProject(
                slice,
                resolvers,
                Map.of(
                        "applicantType", "JOINT",
                        "expedite", "TRUE",
                        "addons", List.of("INSURANCE", "BROKER")));
        Map<String, ParameterVisibility> vis2 = visibilityMap(toggled);
        assertEquals(ParameterVisibility.REQUIRED, vis2.get("spouseName"));
        assertEquals(ParameterVisibility.REQUIRED, vis2.get("expediteReason"));
        assertEquals(ParameterVisibility.OPTIONAL, vis2.get("brokerCode"));
        assertEquals(ParameterVisibility.REQUIRED, vis2.get("priorityNote"));
        assertEquals(Boolean.TRUE, toggled.effectiveValues().get("expedite"));
    }

    @Test
    void applyProfileOverlaysOnlyMatchingParametersAndWrapsSecrets() {
        List<ParameterResolver> resolvers = List.of(
                RunParameter.string("customerId").global(),
                RunParameter.stringList("tags").global(),
                RunParameter.secret("apiToken").global());
        ParameterProjection projection =
                ParameterEngine.resolveAndProject(sliceWithSteps(List.of()), resolvers, Map.of());

        Profile profile = new Profile(
                "staging",
                "Staging Profile",
                "Staging defaults",
                Map.of(
                        "customerId", "CUST-99",
                        "tags", List.of("vip", "fast"),
                        "apiToken", "tok-live-secret",
                        "irrelevantParam", "should-not-be-injected"));

        Map<String, Object> overlaid = ParameterEngine.applyProfile(
                profile, projection.parameters(), Map.of("customerId", "CUST-OLD", "existing", "keep"));

        assertEquals("CUST-99", overlaid.get("customerId"));
        assertEquals(List.of("vip", "fast"), overlaid.get("tags"));
        assertEquals("keep", overlaid.get("existing"));
        assertFalse(overlaid.containsKey("irrelevantParam"));
        Secret<?> secret = assertInstanceOf(Secret.class, overlaid.get("apiToken"));
        assertEquals("[REDACTED]", secret.toString());
        assertEquals("tok-live-secret", secret.reveal());
    }

    @Test
    void validateAndResolveRejectsUnknownMissingAndInvalidValues() {
        List<ParameterResolver> resolvers = List.of(
                RunParameter.string("customerId").required().pattern("^CUST-\\d+$").global(),
                RunParameter.bool("dryRun").required().global(),
                RunParameter.singleSelect("env", "DEV", "STAGE").required().global(),
                RunParameter.multiSelect("features", "A", "B", "C").required().global(),
                RunParameter.stringList("emails").required().global(),
                RunParameter.secret("apiKey").required().global());

        // Missing all required + unknown key
        ValidationOutcome missing = ParameterEngine.validateAndResolve(
                sliceWithSteps(List.of()),
                resolvers,
                List.of(),
                Map.of("bogusParam", "123"));
        ValidationOutcome.Invalid invalidMissing = assertInstanceOf(ValidationOutcome.Invalid.class, missing);
        assertTrue(invalidMissing.fieldErrors().containsKey("bogusParam"));
        assertTrue(invalidMissing.fieldErrors().containsKey("customerId"));
        assertTrue(invalidMissing.fieldErrors().containsKey("dryRun"));
        assertTrue(invalidMissing.fieldErrors().containsKey("env"));
        assertTrue(invalidMissing.fieldErrors().containsKey("features"));
        assertTrue(invalidMissing.fieldErrors().containsKey("emails"));
        assertTrue(invalidMissing.fieldErrors().containsKey("apiKey"));

        // Invalid formats/options
        ValidationOutcome badFormats = ParameterEngine.validateAndResolve(
                sliceWithSteps(List.of()),
                resolvers,
                List.of(),
                Map.of(
                        "customerId", "BAD-ID",
                        "dryRun", "maybe",
                        "env", "PROD",
                        "features", List.of("A", "Z"),
                        "emails", "   ",
                        "apiKey", "   "));
        ValidationOutcome.Invalid invalidFormats = assertInstanceOf(ValidationOutcome.Invalid.class, badFormats);
        assertTrue(invalidFormats.fieldErrors().get("customerId").contains("pattern"));
        assertEquals("Must be true or false", invalidFormats.fieldErrors().get("dryRun"));
        assertTrue(invalidFormats.fieldErrors().get("env").contains("DEV, STAGE"));
        assertTrue(invalidFormats.fieldErrors().get("features").contains("Z"));
        assertEquals("At least one value is required", invalidFormats.fieldErrors().get("emails"));
        assertEquals("This parameter is required", invalidFormats.fieldErrors().get("apiKey"));
    }

    @Test
    void validateAndResolveCoercesValuesWrapsSecretsAndWorksWithRunContext() {
        List<ParameterResolver> resolvers = List.of(
                RunParameter.string("customerId").required().pattern("^CUST-\\d+$").global(),
                RunParameter.bool("dryRun").required().global(),
                RunParameter.singleSelect("env", "DEV", "STAGE").defaultValue("DEV").global(),
                RunParameter.multiSelect("features", "A", "B", "C").global(),
                RunParameter.stringList("items").global(),
                RunParameter.secret("apiKey").required().global(),
                RunParameter.string("hiddenField")
                        .visibleWhen("env", "STAGE")
                        .required()
                        .pattern("^NEVER$")
                        .global());

        Map<String, Object> submitted = new LinkedHashMap<>();
        submitted.put("customerId", "CUST-42");
        submitted.put("dryRun", "false");
        submitted.put("features", "A, C");
        submitted.put("items", "alpha\nbeta, gamma");
        submitted.put("apiKey", "s3cr3t-value");
        submitted.put("hiddenField", "stale-value-ignored-because-hidden");

        ValidationOutcome outcome = ParameterEngine.validateAndResolve(
                sliceWithSteps(List.of()), resolvers, List.of(), submitted);

        ValidationOutcome.Valid valid = assertInstanceOf(ValidationOutcome.Valid.class, outcome);
        Map<String, Object> values = valid.resolvedRunValues();
        assertEquals("CUST-42", values.get("customerId"));
        assertEquals(Boolean.FALSE, values.get("dryRun"));
        assertEquals("DEV", values.get("env"));
        assertEquals(List.of("A", "C"), values.get("features"));
        assertEquals(List.of("alpha", "beta", "gamma"), values.get("items"));
        assertFalse(values.containsKey("hiddenField"));

        Secret<?> secret = assertInstanceOf(Secret.class, values.get("apiKey"));
        assertEquals("[REDACTED]", secret.toString());
        assertEquals("s3cr3t-value", secret.reveal());

        // Verify seamless integration with RunContext
        RunContext ctx = RunContext.create(false, values, msg -> {});
        assertEquals(Optional.of("CUST-42"), ctx.stringParam("customerId"));
        assertEquals(Optional.of(Boolean.FALSE), ctx.booleanParam("dryRun"));
        assertEquals(List.of("alpha", "beta", "gamma"), ctx.listParam("items"));
        assertEquals("s3cr3t-value", ctx.secretParam("apiKey").orElseThrow().reveal());
    }

    @Test
    void consumerValidatorReceivesResolvedValuesWithRedactedSecretsAndMergesErrors() {
        List<ParameterResolver> resolvers = List.of(
                RunParameter.string("minAmount").defaultValue("100").global(),
                RunParameter.string("maxAmount").defaultValue("50").global(),
                RunParameter.secret("token").required().global());

        ParameterValidator crossField = (slice, values) -> {
            // Secret must arrive wrapped as Secret, never as raw String
            assertInstanceOf(Secret.class, values.get("token"));
            int min = Integer.parseInt((String) values.get("minAmount"));
            int max = Integer.parseInt((String) values.get("maxAmount"));
            if (min > max) {
                return Map.of("maxAmount", "maxAmount must be >= minAmount", "ignored", "   ");
            }
            return Map.of();
        };

        ValidationOutcome outcome = ParameterEngine.validateAndResolve(
                sliceWithSteps(List.of()),
                resolvers,
                List.of(crossField),
                Map.of("token", "top-secret-99"));

        ValidationOutcome.Invalid invalid = assertInstanceOf(ValidationOutcome.Invalid.class, outcome);
        assertEquals(Map.of("maxAmount", "maxAmount must be >= minAmount"), invalid.fieldErrors());
        assertFalse(invalid.fieldErrors().toString().contains("top-secret-99"));
    }

    @Test
    void secretConfidentialityHidesDefaultsAndNeverEchoesRawValues() {
        List<ParameterResolver> resolvers = List.of(
                RunParameter.secret("apiKey").defaultValue("raw-default-secret").global());

        ParameterProjection projection =
                ParameterEngine.resolveAndProject(sliceWithSteps(List.of()), resolvers, Map.of());
        ProjectedParameter projected = projection.parameters().get(0);
        assertEquals(Optional.empty(), projected.defaultValue());
        assertFalse(projected.toString().contains("raw-default-secret"));
        assertFalse(projection.effectiveValues().toString().contains("raw-default-secret"));
        assertInstanceOf(Secret.class, projection.effectiveValues().get("apiKey"));

        // Direct ProjectedParameter construction also strips Secret defaults
        ProjectedParameter direct = new ProjectedParameter(
                "k",
                "K",
                "",
                RunParameter.Type.STRING,
                ParameterVisibility.OPTIONAL,
                Optional.of(new Secret<>("leak")),
                List.of(),
                "",
                "");
        assertEquals(Optional.empty(), direct.defaultValue());

        // Non-string invalid secret value must not echo the value in the error message
        ValidationOutcome invalidSecret = ParameterEngine.validateAndResolve(
                sliceWithSteps(List.of()),
                resolvers,
                List.of(),
                Map.of("apiKey", 987654321));
        ValidationOutcome.Invalid invalid = assertInstanceOf(ValidationOutcome.Invalid.class, invalidSecret);
        assertFalse(invalid.fieldErrors().get("apiKey").contains("987654321"));

        // Pre-wrapped Secret<String> validates cleanly
        ValidationOutcome preWrapped = ParameterEngine.validateAndResolve(
                sliceWithSteps(List.of()),
                resolvers,
                List.of(),
                Map.of("apiKey", new Secret<>("already-wrapped")));
        ValidationOutcome.Valid valid = assertInstanceOf(ValidationOutcome.Valid.class, preWrapped);
        assertEquals("already-wrapped", ((Secret<?>) valid.resolvedRunValues().get("apiKey")).reveal());
    }

    @Test
    void optionalParametersAllowBlankAndEmptyValues() {
        List<ParameterResolver> resolvers = List.of(
                RunParameter.string("note").pattern("^[A-Z]+$").global(),
                RunParameter.bool("flag").global(),
                RunParameter.singleSelect("choice", "X", "Y").global(),
                RunParameter.multiSelect("multi", "X", "Y").global(),
                RunParameter.stringList("list").global(),
                RunParameter.secret("optSecret").global());

        ValidationOutcome outcome = ParameterEngine.validateAndResolve(
                sliceWithSteps(List.of()),
                resolvers,
                List.of(),
                Map.of(
                        "note", "  ",
                        "flag", " ",
                        "choice", "",
                        "multi", List.of(),
                        "list", "",
                        "optSecret", ""));
        ValidationOutcome.Valid valid = assertInstanceOf(ValidationOutcome.Valid.class, outcome);
        assertTrue(valid.resolvedRunValues().isEmpty());
    }

    @Test
    void domainTypeInvariantsRejectInvalidConstruction() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ProjectedParameter(
                        " ",
                        "Label",
                        "",
                        RunParameter.Type.STRING,
                        ParameterVisibility.OPTIONAL,
                        Optional.empty(),
                        List.of(),
                        "",
                        ""));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ProjectedParameter(
                        "name",
                        " ",
                        "",
                        RunParameter.Type.STRING,
                        ParameterVisibility.OPTIONAL,
                        Optional.empty(),
                        List.of(),
                        "",
                        ""));
        assertThrows(IllegalArgumentException.class, () -> new ValidationOutcome.Invalid(Map.of()));
    }

    @Test
    void prepareTeardownParametersWrapsDeclaredSecretsAndPreservesDynamicParams() {
        List<ParameterResolver> resolvers = List.of(
                RunParameter.string("customerId").global(),
                RunParameter.secret("apiToken").global());
        List<String> mutableList = new java.util.ArrayList<>(List.of("a", "b"));
        Map<String, Object> submitted = new LinkedHashMap<>();
        submitted.put("customerId", "CUST-10");
        submitted.put("apiToken", "super-secret-val");
        submitted.put("childId.Freja", "DEP-99");
        submitted.put("tags", mutableList);

        Map<String, Object> prepared = ParameterEngine.prepareTeardownParameters(
                List.of(sliceWithSteps(List.of())), resolvers, submitted);

        assertEquals("CUST-10", prepared.get("customerId"));
        assertEquals("DEP-99", prepared.get("childId.Freja"));
        assertEquals(List.of("a", "b"), prepared.get("tags"));
        Secret<?> wrapped = assertInstanceOf(Secret.class, prepared.get("apiToken"));
        assertEquals("[REDACTED]", wrapped.toString());
        assertEquals("super-secret-val", wrapped.reveal());
    }

    private static Map<String, ParameterVisibility> visibilityMap(ParameterProjection projection) {
        Map<String, ParameterVisibility> map = new LinkedHashMap<>();
        for (ProjectedParameter param : projection.parameters()) {
            map.put(param.name(), param.visibility());
        }
        return map;
    }
}
