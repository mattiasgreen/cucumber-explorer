package explorer.examples;

import explorer.CucumberExplorer;
import explorer.api.ParameterResolver;
import explorer.api.Profile;
import explorer.api.RunParameter;
import explorer.api.StepDescriptor;
import explorer.examples.portal.DummyPortalServer;
import explorer.examples.steps.PortalRuntime;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Consumer bootstrap demonstrating how to launch Cucumber Explorer directly against
 * {@code src/test/} without moving feature files or modifying step definitions.
 */
public final class ExplorerMain {

    private ExplorerMain() {}

    public static void main(String[] args) throws IOException {
        String portalHost = envOrDefault("PORTAL_BIND_HOST", "127.0.0.1");
        int portalPort = Integer.parseInt(envOrDefault("PORTAL_PORT", "8095"));

        try (DummyPortalServer portal = new DummyPortalServer(portalHost, portalPort)) {
            portal.start();
            PortalRuntime.useExternalServer(portal.baseUrl());
            System.out.println("Examples Portal running at " + portal.baseUrl());

            configureBuilder().startAndBlock();
        }
    }

    public static CucumberExplorer.Builder configureBuilder() {
        return CucumberExplorer.builder()
                .features("classpath:features")
                .glue("explorer.examples.steps")
                .parameter(RunParameter.singleSelect("environment", "local", "qa", "staging")
                        .label("Environment")
                        .description("Target environment propagated via X-Environment")
                        .defaultValue("local")
                        .required()
                        .build())
                .parameter(RunParameter.singleSelect("mode", "mocked", "integrated")
                        .label("Execution Mode")
                        .description("Choose mocked downstream services or integrated live QA identities")
                        .defaultValue("mocked")
                        .required()
                        .build())
                .parameter(RunParameter.multiSelect(
                                "mockServices", "credit-bureau", "payout-gateway", "identity-provider")
                        .label("Mocked Services")
                        .description("Services stubbed via X-Mock-Services when mode=mocked")
                        .defaultValue(List.of("credit-bureau", "payout-gateway"))
                        .visibleWhen("mode", "mocked")
                        .build())
                .parameter(RunParameter.secret("apiToken")
                        .label("API Token")
                        .description("Optional bearer token for integrated environments (always redacted)")
                        .build())
                .parameterResolver(RunParameter.string("customerId")
                        .label("Primary Customer ID")
                        .description("Existing customer or policyholder ID")
                        .requiredWhen("mode", "integrated")
                        .whenStepMatches("(?i)primary applicant|policyholder"))
                .parameterResolver(RunParameter.string("spouseCustomerId")
                        .label("Spouse Customer ID")
                        .description("Co-signing spouse customer ID (appears only when spouse steps are in Slice)")
                        .requiredWhen("mode", "integrated")
                        .whenStepMatches("(?i)spouse"))
                .parameterResolver(RunParameter.singleSelect("payoutCurrency", "SEK", "EUR", "NOK")
                        .label("Payout Currency")
                        .description("Reimbursement currency for @reimbursement scenarios")
                        .defaultValue("SEK")
                        .whenAnyTag("@reimbursement"))
                .parameterResolver(householdChildrenResolver())
                .profile(new Profile(
                        "local-mocked",
                        "Local (Mocked)",
                        "Fast local exploration with credit-bureau and payout-gateway mocked",
                        Map.of(
                                "environment", "local",
                                "mode", "mocked",
                                "mockServices", List.of("credit-bureau", "payout-gateway"),
                                "payoutCurrency", "SEK")))
                .profile(new Profile(
                        "qa-integrated-household-a",
                        "QA Integrated — Household A",
                        "Pre-filled integrated QA household with primary, spouse, and 3 dependent IDs",
                        Map.of(
                                "environment", "qa",
                                "mode", "integrated",
                                "customerId", "CUST-QA-1001",
                                "spouseCustomerId", "CUST-QA-1002",
                                "payoutCurrency", "SEK",
                                "childId.Alice", "DEP-QA-201",
                                "childId.Bob", "DEP-QA-202",
                                "childId.Clara", "DEP-QA-203")));
    }

    static ParameterResolver householdChildrenResolver() {
        return slice -> {
            List<RunParameter> resolved = new ArrayList<>();
            for (StepDescriptor step : slice.stepsMatching("(?i)insured children")) {
                for (Map<String, String> row : step.dataTableRows()) {
                    String childName = row.getOrDefault("name", "").trim();
                    if (!childName.isEmpty()) {
                        resolved.add(RunParameter.string("childId." + childName)
                                .label("Child ID (" + childName + ")")
                                .description("Optional dependent ID for " + childName)
                                .requiredWhen("mode", "integrated")
                                .build());
                    }
                }
            }
            return resolved;
        };
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
