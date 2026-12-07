package explorer.examples;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.RunningExplorer;
import explorer.api.ExplorerContext;
import explorer.examples.portal.DummyPortalServer;
import explorer.examples.steps.PortalRuntime;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

/**
 * End-to-end integration test proving the complete zero-invasion retrofit in {@code examples/}:
 * Catalog discovery, dynamic DataTable/step-text/tag parameter resolution, partial Slice execution,
 * Handoff Card portal deep links, Logback per-Run log streaming, and Secret redaction.
 */
@Execution(ExecutionMode.SAME_THREAD)
class ExamplesExplorerIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Test
    void inactiveExplorerContextDefaultsToCiTeardownEnabled() {
        assertFalse(ExplorerContext.current().isActive());
        assertTrue(ExplorerContext.current().isTeardownEnabled());
    }

    @Test
    void explorerRunsPartialLoanSliceAndFamilyClaimWithPortalHandoffAndRedactedSecret() throws Exception {
        try (DummyPortalServer portal = new DummyPortalServer("127.0.0.1", 0);
                RunningExplorer explorer = ExplorerMain.configureBuilder().port(0).start()) {
            portal.start();
            PortalRuntime.useExternalServer(portal.baseUrl());

            String catalogJson = get(explorer.baseUrl() + "/api/catalog");
            assertTrue(catalogJson.contains("Hello Cucumber"));
            assertTrue(catalogJson.contains("Loan Application"));
            assertTrue(catalogJson.contains("Family Insurance Claim & Reimbursement"));
            assertTrue(catalogJson.contains("Local (Mocked)"));
            assertTrue(catalogJson.contains("QA Integrated"));

            String loanFeatureUri = extractFeatureUri(catalogJson, "02-loan-application.feature");
            String claimFeatureUri = extractFeatureUri(catalogJson, "03-insurance-claim.feature");

            // 1. Preview Joint Loan Application (scenarioIndex=1) up to step 3 (before spouse steps):
            //    spouseCustomerId must be absent.
            String previewStep3 = postJson(
                    explorer.baseUrl() + "/api/preview",
                    "{\"featureUri\":\"" + loanFeatureUri + "\",\"scenarioIndex\":1,\"stopAtStep\":3}");
            assertTrue(previewStep3.contains("\"name\":\"customerId\""));
            assertFalse(previewStep3.contains("\"name\":\"spouseCustomerId\""));

            // Preview up to step 5 (includes spouse steps): spouseCustomerId must appear.
            String previewStep5 = postJson(
                    explorer.baseUrl() + "/api/preview",
                    "{\"featureUri\":\"" + loanFeatureUri + "\",\"scenarioIndex\":1,\"stopAtStep\":5}");
            assertTrue(previewStep5.contains("\"name\":\"spouseCustomerId\""));

            // 2. Execute partial Slice (steps 1..4: through co-sign invite, stopping before spouse signs)
            //    with teardownEnabled=false and a secret apiToken.
            String secretValue = "SUPER_SECRET_TOKEN_998877";
            String loanRunSse = postJson(
                    explorer.baseUrl() + "/api/runs",
                    """
                    {
                      "featureUri": "%s",
                      "scenarioIndex": 1,
                      "stopAtStep": 4,
                      "teardownEnabled": false,
                      "paramValues": {
                        "environment": "qa",
                        "mode": "mocked",
                        "mockServices": ["credit-bureau", "payout-gateway"],
                        "customerId": "CUST-EXP-42",
                        "apiToken": "%s"
                      }
                    }
                    """.formatted(loanFeatureUri, secretValue));
            assertTrue(loanRunSse.contains("event: run_finished"), "SSE output:\n" + loanRunSse);
            assertTrue(loanRunSse.contains("\"status\":\"PASSED\""), "SSE output:\n" + loanRunSse);
            assertTrue(loanRunSse.contains("Open Loan Portal"));
            assertTrue(loanRunSse.contains("event: log"), "SLF4J logs should stream via ExplorerLogbackAppender");
            assertFalse(loanRunSse.contains(secretValue), "Secret apiToken must never appear in SSE stream");

            String loanPortalUrl = extractFirstMatch(
                    loanRunSse, Pattern.compile("(http://127\\.0\\.0\\.1:\\d+/portal/loans/LOAN-\\d+)"));
            String loanPortalHtml = get(loanPortalUrl);
            assertTrue(loanPortalHtml.contains("CUST-EXP-42"));
            assertTrue(loanPortalHtml.contains("CREDIT_CHECKED_PRIMARY"), "Portal HTML:\n" + loanPortalHtml);
            assertTrue(loanPortalHtml.contains("credit-bureau,payout-gateway"));
            assertTrue(loanPortalHtml.contains("exp-"));
            assertFalse(loanPortalHtml.contains("TORN_DOWN"), "Teardown was disabled for exploratory Run");

            // 3. Preview Family Insurance Claim (scenarioIndex=0, 3 children):
            //    dynamic DataTable resolver emits childId.Alice/Bob/Clara + payoutCurrency.
            String claimPreview = postJson(
                    explorer.baseUrl() + "/api/preview",
                    "{\"featureUri\":\"" + claimFeatureUri + "\",\"scenarioIndex\":0}");
            assertTrue(claimPreview.contains("\"name\":\"childId.Alice\""));
            assertTrue(claimPreview.contains("\"name\":\"childId.Bob\""));
            assertTrue(claimPreview.contains("\"name\":\"childId.Clara\""));
            assertTrue(claimPreview.contains("\"name\":\"payoutCurrency\""));

            // 4. Execute full Family Insurance Claim with childId.* bindings and verify portal + reimbursement ledger.
            String claimRunSse = postJson(
                    explorer.baseUrl() + "/api/runs",
                    """
                    {
                      "featureUri": "%s",
                      "scenarioIndex": 0,
                      "teardownEnabled": false,
                      "paramValues": {
                        "environment": "qa",
                        "mode": "integrated",
                        "customerId": "CUST-QA-1001",
                        "spouseCustomerId": "CUST-QA-1002",
                        "payoutCurrency": "EUR",
                        "childId.Alice": "DEP-QA-201",
                        "childId.Bob": "DEP-QA-202",
                        "childId.Clara": "DEP-QA-203"
                      }
                    }
                    """.formatted(claimFeatureUri));
            assertTrue(claimRunSse.contains("\"status\":\"PASSED\""), "SSE output:\n" + claimRunSse);
            assertTrue(claimRunSse.contains("Open Claim Portal"));
            assertTrue(claimRunSse.contains("Open Reimbursement Ledger"));

            String claimPortalUrl = extractFirstMatch(
                    claimRunSse, Pattern.compile("(http://127\\.0\\.0\\.1:\\d+/portal/claims/CLM-\\d+)"));
            String claimHtml = get(claimPortalUrl);
            assertTrue(claimHtml.contains("DEP-QA-201"));
            assertTrue(claimHtml.contains("DEP-QA-202"));
            assertTrue(claimHtml.contains("DEP-QA-203"));
            assertTrue(claimHtml.contains("Flight SK104 delayed baggage replacement essentials"));

            String reimbursementHtml = get(claimPortalUrl + "/reimbursement");
            assertTrue(reimbursementHtml.contains("PAYOUT_COMPLETED"));
            assertTrue(reimbursementHtml.contains("6400 EUR"));
            assertTrue(reimbursementHtml.contains("CUST-QA-1002"));
        }
    }

    private static String get(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, resp.statusCode(), "GET " + url + " failed: " + resp.body());
        return resp.body();
    }

    private static String postJson(String url, String body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, resp.statusCode(), "POST " + url + " failed: " + resp.body());
        return resp.body();
    }

    private static String extractFeatureUri(String catalogJson, String fileSuffix) {
        Pattern pattern = Pattern.compile("\"uri\":\"([^\"]*" + Pattern.quote(fileSuffix) + ")\"");
        return extractFirstMatch(catalogJson, pattern);
    }

    private static String extractFirstMatch(String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        assertTrue(matcher.find(), "Pattern " + pattern + " did not match in:\n" + text);
        return matcher.group(1);
    }
}
