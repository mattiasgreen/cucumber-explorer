package explorer.examples;

import explorer.CucumberExplorer;
import explorer.api.ParameterResolver;
import explorer.api.Profile;
import explorer.api.RunContext;
import explorer.api.RunParameter;
import explorer.api.Secret;
import explorer.api.StepDescriptor;
import explorer.examples.portal.DummyPortalServer;
import explorer.examples.steps.PortalApiClient;
import explorer.examples.steps.PortalRuntime;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Consumer bootstrap demonstrating how to launch Cucumber Explorer directly against
 * {@code src/test/} without moving feature files or modifying step definitions.
 */
public final class ExplorerMain {

    private static final Logger LOG = LoggerFactory.getLogger(ExplorerMain.class);
    private static final HttpClient BASELINE_HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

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
                                "childId.Clara", "DEP-QA-203")))
                .baselineCallback(ExplorerMain::resetToBaseline);
    }

    static void resetToBaseline(RunContext ctx) {
        Set<String> identities = new LinkedHashSet<>();
        ctx.stringParam("customerId").filter(s -> !s.isBlank()).ifPresent(identities::add);
        ctx.stringParam("spouseCustomerId").filter(s -> !s.isBlank()).ifPresent(identities::add);
        for (String childId : ctx.paramsWithPrefix("childId.").values()) {
            if (!childId.isBlank()) {
                identities.add(childId);
            }
        }
        String form = "identities=" + PortalApiClient.encode(String.join(",", identities));
        HttpRequest.Builder req = HttpRequest.newBuilder()
                .uri(URI.create(PortalRuntime.baseUrl() + "/api/baseline"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8));
        ctx.secretParam("apiToken")
                .map(Secret::reveal)
                .filter(tok -> !tok.isBlank())
                .ifPresent(tok -> req.header("Authorization", "Bearer " + tok));

        HttpResponse<String> resp;
        try {
            resp = BASELINE_HTTP.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new UncheckedIOException("Portal baseline request failed", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Portal baseline request interrupted", ex);
        }
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("Portal baseline reset failed with HTTP " + resp.statusCode());
        }
        int removedLoans = PortalApiClient.extractJsonInt(resp.body(), "removedLoans");
        int removedClaims = PortalApiClient.extractJsonInt(resp.body(), "removedClaims");
        String summary = "Converged to Baseline: removed " + removedLoans + " loans and " + removedClaims
                + " claims for " + identities.size() + " identities";
        LOG.info("Baseline convergence completed: {}", summary);
        ctx.record("Baseline Summary", summary);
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
