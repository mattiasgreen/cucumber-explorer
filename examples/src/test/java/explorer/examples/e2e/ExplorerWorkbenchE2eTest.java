package explorer.examples.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.sun.net.httpserver.HttpServer;
import explorer.examples.steps.PortalRuntime;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

/**
 * Ring 3 Playwright E2E suite verifying every Cucumber Explorer v1 user journey against
 * the real {@code examples/} server and in-process {@code DummyPortalServer}.
 */
@Tag("e2e")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class ExplorerWorkbenchE2eTest {

    private ExplorerE2eHarness harness;

    @BeforeAll
    void startHarness() throws IOException {
        harness = new ExplorerE2eHarness();
    }

    @AfterAll
    void stopHarness() {
        if (harness != null) {
            harness.close();
        }
    }

    @Test
    void rootAndSubpathDeploymentsLoadAndRunWithZeroConsoleOr404Errors() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();

            // 1. Root deployment (/)
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");
            assertThat(page.getByTestId("version-badge")).containsText("cucumber-explorer ");
            assertThat(page.getByTestId("scenario-title")).isVisible();

            // 2. Subpath deployment (/explorer/) via reverse proxy
            page.navigate(harness.subpathUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");
            assertThat(page.getByTestId("version-badge")).containsText("cucumber-explorer ");

            selectScenario(page, "Basic greeting workflow");
            assertThat(page.getByTestId("run-slice-btn")).isEnabled();
            page.getByTestId("run-slice-btn").click();

            assertThat(page.getByTestId("run-banner")).containsText("PASSED");
            assertThat(page.getByTestId("artifacts-list")).containsText("Hello, World");
        }
    }

    @Test
    void catalogSearchAndTagFiltering() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

            Locator search = page.getByTestId("catalog-search");
            search.fill("@joint-application");
            assertThat(page.getByTestId("catalog-count")).hasText("1 / 6");
            assertThat(page.locator("button.scenario-item")).hasCount(1);
            assertThat(page.locator("button.scenario-item").first())
                    .containsText("Joint mortgage application requiring spouse co-signature");

            search.fill("@reimbursement");
            assertThat(page.getByTestId("catalog-count")).hasText("2 / 6");
            assertThat(page.locator("button.scenario-item")).hasCount(2);

            search.fill("");
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");
            assertThat(page.locator("button.scenario-item")).hasCount(6);
        }
    }

    @Test
    void stopStepSlicingHidesSpouseAtStep4AndRevealsRequiredSpouseAtStep5() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

            selectScenario(page, "Joint mortgage application requiring spouse co-signature");
            assertThat(page.getByTestId("param-input-mode")).isVisible();

            // Switch to integrated mode so step-activated identities become REQUIRED.
            page.getByTestId("param-input-mode").selectOption("integrated");

            // Step 4: primary applicant credit check (no spouse steps in Slice 1..4).
            page.getByTestId("step-stop-btn-4").click();
            assertThat(page.getByTestId("run-slice-btn")).hasText("Run Slice (1..4)");
            assertThat(page.getByTestId("param-field-customerId")).isVisible();
            assertThat(page.getByTestId("param-field-customerId").locator(".req-star")).isVisible();
            assertThat(page.getByTestId("param-field-spouseCustomerId")).hasCount(0);

            // Step 5: co-signature invitation sent to spouse (activates spouseCustomerId as REQUIRED).
            page.getByTestId("step-stop-btn-5").click();
            assertThat(page.getByTestId("run-slice-btn")).hasText("Run Slice (1..5)");
            assertThat(page.getByTestId("param-field-spouseCustomerId")).isVisible();
            assertThat(page.getByTestId("param-field-spouseCustomerId").locator(".req-star")).isVisible();
        }
    }

    @Test
    void scenarioOutlineExampleRowSelectionAndInlineColumnOverride() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

            selectScenario(page, "Personalized greetings");
            assertThat(page.getByTestId("example-picker-card")).isVisible();

            // Select Examples row 2 (index 1: Astrid / sv / Hej, Astrid).
            page.getByTestId("example-select").selectOption("1");
            assertThat(page.getByTestId("example-override-name")).hasValue("Astrid");
            assertThat(page.getByTestId("example-override-lang")).hasValue("sv");

            // Override inline columns and execute.
            page.getByTestId("example-override-name").fill("Freja");
            page.getByTestId("example-override-expected").fill("Hej, Freja");

            page.getByTestId("run-slice-btn").click();
            assertThat(page.getByTestId("run-banner")).containsText("PASSED");
            assertThat(page.getByTestId("artifacts-list")).containsText("Hej, Freja");
        }
    }

    @Test
    void dataTableRowAddRemoveAndDocStringEditingDynamicallyUpdatesChildParameters() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

            selectScenario(page, "Family travel disruption claim with 3 children");
            assertThat(page.locator("[data-testid=\"param-field-childId.Alice\"]")).isVisible();
            assertThat(page.locator("[data-testid=\"param-field-childId.Bob\"]")).isVisible();
            assertThat(page.locator("[data-testid=\"param-field-childId.Clara\"]")).isVisible();

            // Step 3 contains the insured children DataTable. Add a 4th child row.
            page.getByTestId("dt-add-row-3").click();
            page.getByTestId("dt-cell-3-4-0").fill("Freja");
            page.getByTestId("dt-cell-3-4-1").fill("4");
            page.getByTestId("dt-cell-3-4-2").fill("daughter");

            // Dynamic ParameterResolver immediately surfaces childId.Freja!
            assertThat(page.locator("[data-testid=\"param-field-childId.Freja\"]")).isVisible();

            // Remove Clara (row 3) and confirm childId.Clara disappears while childId.Freja stays.
            page.getByTestId("dt-remove-row-3-3").click();
            assertThat(page.locator("[data-testid=\"param-field-childId.Clara\"]")).hasCount(0);
            assertThat(page.locator("[data-testid=\"param-field-childId.Freja\"]")).isVisible();

            // Edit DocString on Step 6 and confirm synthesized slice preview reflects both edits.
            String updatedSummary = "E2E updated baggage receipt summary for Alice, Bob, and Freja";
            page.getByTestId("docstring-6").fill(updatedSummary);
            page.getByTestId("slice-preview-details").locator("summary").click();
            assertThat(page.getByTestId("slice-preview")).containsText("Freja");
            assertThat(page.getByTestId("slice-preview")).containsText(updatedSummary);
        }
    }

    @Test
    void profileApplicationAndUrlDeepLinkReloadExcludesSecrets() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

            selectScenario(page, "Joint mortgage application requiring spouse co-signature");
            page.getByTestId("profile-btn-qa-integrated-household-a").click();

            assertThat(page.getByTestId("param-input-environment")).hasValue("qa");
            assertThat(page.getByTestId("param-input-mode")).hasValue("integrated");
            assertThat(page.getByTestId("param-input-customerId")).hasValue("CUST-QA-1001");
            assertThat(page.getByTestId("param-input-spouseCustomerId")).hasValue("CUST-QA-1002");

            // Enter a SECRET apiToken and verify it NEVER enters window.location.search.
            String secretToken = "TOP_SECRET_API_TOKEN_DO_NOT_LEAK";
            page.getByTestId("param-input-apiToken").fill(secretToken);

            String currentUrl = page.url();
            assertTrue(currentUrl.contains("CUST-QA-1001"), "Expected URL to preserve customerId: " + currentUrl);
            assertTrue(currentUrl.contains("mode=integrated"), "Expected URL to preserve mode: " + currentUrl);
            assertFalse(currentUrl.contains(secretToken), "SECRET value must never appear in URL: " + currentUrl);
            assertFalse(currentUrl.contains("apiToken"), "SECRET param name must never appear in URL: " + currentUrl);

            // Reload via deep-link URL and verify non-secret state is preserved while secret is absent.
            page.reload();
            assertThat(page.getByTestId("scenario-title"))
                    .hasText("Joint mortgage application requiring spouse co-signature");
            assertThat(page.getByTestId("param-input-environment")).hasValue("qa");
            assertThat(page.getByTestId("param-input-mode")).hasValue("integrated");
            assertThat(page.getByTestId("param-input-customerId")).hasValue("CUST-QA-1001");
            assertThat(page.getByTestId("param-input-spouseCustomerId")).hasValue("CUST-QA-1002");
            assertThat(page.getByTestId("param-input-apiToken")).hasValue("");
        }
    }

    @Test
    void liveSseStepAndLogStreamingTeardownOptOutAndRealPortalHandoff() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

            selectScenario(page, "Joint mortgage application requiring spouse co-signature");
            page.getByTestId("step-stop-btn-5").click();
            assertThat(page.getByTestId("param-input-customerId")).isVisible();
            assertThat(page.getByTestId("param-input-spouseCustomerId")).isVisible();

            page.getByTestId("param-input-customerId").fill("CUST-E2E-77");
            page.getByTestId("param-input-spouseCustomerId").fill("SPOUSE-E2E-88");
            String secretToken = "SECRET_SSE_TOKEN_98765";
            page.getByTestId("param-input-apiToken").fill(secretToken);

            // Teardown opt-out (unchecked by default in Explorer).
            assertThat(page.getByTestId("teardown-toggle")).not().isChecked();

            page.getByTestId("run-slice-btn").click();
            assertThat(page.getByTestId("run-banner")).containsText("PASSED");

            // Verify steps 1..5 passed and steps 6..8 were excluded.
            for (int i = 1; i <= 5; i++) {
                assertThat(page.getByTestId("step-meta-" + i)).containsText("PASSED");
            }

            // Verify streamed Cucumber + SLF4J logs are visible and redact the secret.
            assertThat(page.getByTestId("logs-panel")).isVisible();
            assertThat(page.getByTestId("logs-list")).containsText("Loan origination API ready");
            assertThat(page.getByTestId("logs-list")).containsText("Created loan LOAN-");
            String logsText = page.getByTestId("logs-list").textContent();
            assertNotNull(logsText);
            assertFalse(logsText.contains(secretToken), "Secret token must never appear in streamed logs");

            // Click the Handoff Card portal deep link and verify the real Dummy Portal renders the loan!
            Locator portalLink = page.locator("#handoffCard a.artifact-link").first();
            assertThat(portalLink).isVisible();
            Page portalPopup = page.waitForPopup(portalLink::click);
            portalPopup.waitForLoadState();
            assertThat(portalPopup.locator("body")).containsText("CUST-E2E-77");
            assertThat(portalPopup.locator("body")).containsText("AWAITING_SPOUSE_SIGNATURE");
            String portalBody = portalPopup.locator("body").textContent();
            assertNotNull(portalBody);
            assertFalse(portalBody.contains("TORN_DOWN"), "Teardown opt-out must preserve created loan state");
            portalPopup.close();
        }
    }

    @Test
    void midRunFailureRendersInlineErrorStackTraceSkippedStepsAndPartialHandoffCard() throws Exception {
        // Wrap DummyPortalServer with a tiny fault-injecting proxy that fails /co-sign-invite (step 5)
        // after step 3 has already created a real LOAN-* resource, proving mid-run diagnostics!
        try (FaultInjectingPortalProxy faultProxy =
                new FaultInjectingPortalProxy(harness.portalBaseUrl(), "/co-sign-invite")) {
            faultProxy.start();
            PortalRuntime.useExternalServer(faultProxy.baseUrl());
            try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
                Page page = session.page();
                page.navigate(harness.rootUrl());
                assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

                selectScenario(page, "Joint mortgage application requiring spouse co-signature");
                assertThat(page.getByTestId("run-slice-btn")).hasText("Run Slice (1..8)");
                page.getByTestId("run-slice-btn").click();

                assertThat(page.getByTestId("run-banner")).containsText("FAILED");

                // Steps 1..4 pass, step 5 fails with inline error + collapsible stack trace, steps 6..8 are SKIPPED.
                assertThat(page.getByTestId("step-meta-4")).containsText("PASSED");
                assertThat(page.getByTestId("step-meta-5")).containsText("FAILED");
                assertThat(page.getByTestId("step-error-5")).isVisible();
                assertThat(page.getByTestId("step-error-5")).containsText("expected: <200> but was: <500>");

                Locator stackTraceDetails = page.getByTestId("step-stacktrace-5");
                assertThat(stackTraceDetails).isVisible();
                stackTraceDetails.locator("summary").click();
                assertThat(stackTraceDetails.locator("pre")).containsText("LoanSteps");

                assertThat(page.getByTestId("step-meta-6")).containsText("SKIPPED");
                assertThat(page.getByTestId("step-meta-7")).containsText("SKIPPED");
                assertThat(page.getByTestId("step-meta-8")).containsText("SKIPPED");

                // Partial Handoff Card still renders the LOAN-* created in step 3!
                assertThat(page.getByTestId("handoff-card")).isVisible();
                assertThat(page.getByTestId("artifacts-list")).containsText("LOAN-");
                assertThat(page.getByTestId("artifacts-list")).containsText("Open Loan Portal");
            } finally {
                PortalRuntime.useExternalServer(harness.portalBaseUrl());
            }
        }
    }

    @Test
    void footerProvenanceBadgeAndCopyAnonymizedDiagnosticReport() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

            // Verify footer provenance badge.
            Locator badge = page.getByTestId("version-badge");
            assertThat(badge).isVisible();
            assertThat(badge).containsText("cucumber-explorer ");
            String title = badge.getAttribute("title");
            assertNotNull(title);
            assertTrue(title.contains("Java "), "Expected version tooltip to include Java runtime: " + title);

            // Enter a SECRET apiToken, then click Copy Anonymized Diagnostic Report.
            String secretValue = "DIAGNOSTIC_SECRET_XYZ_999";
            page.getByTestId("param-input-apiToken").fill(secretValue);

            page.getByTestId("copy-diagnostics-btn").click();
            assertThat(page.getByTestId("toast")).containsText("Copied anonymized diagnostic report to clipboard");

            String clipboardText = (String) page.evaluate("() => navigator.clipboard.readText()");
            assertNotNull(clipboardText);
            assertTrue(clipboardText.contains("\"server\""), "Expected server diagnostics section");
            assertTrue(clipboardText.contains("\"client\""), "Expected client diagnostics section");
            assertTrue(clipboardText.contains("[REDACTED]"), "Expected redacted secret placeholder");
            assertFalse(
                    clipboardText.contains(secretValue),
                    "Secret value must never appear in anonymized diagnostic report");
        }
    }

    @Test
    void declarativeBaselineOnDemandPreRunConvergenceAndRecentRunsPersistence() throws Exception {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");
            assertThat(page.getByTestId("baseline-reset-btn")).isVisible();
            assertThat(page.getByTestId("baseline-before-run-toggle")).isVisible();
            assertThat(page.getByTestId("baseline-before-run-toggle")).not().isChecked();

            // 1. Run Family travel disruption claim with QA profile and teardownEnabled=false + SECRET apiToken.
            selectScenario(page, "Family travel disruption claim with 3 children");
            page.getByTestId("profile-btn-qa-integrated-household-a").click();
            assertThat(page.getByTestId("param-input-customerId")).hasValue("CUST-QA-1001");
            String secretToken = "E2E_BASELINE_SECRET_DO_NOT_LEAK";
            page.getByTestId("param-input-apiToken").fill(secretToken);
            assertThat(page.getByTestId("teardown-toggle")).not().isChecked();

            page.getByTestId("run-slice-btn").click();
            assertThat(page.getByTestId("run-banner")).containsText("PASSED");

            // Extract created Claim ID and confirm it exists in DummyPortalServer.
            String artifactsText = page.getByTestId("artifacts-list").textContent();
            assertNotNull(artifactsText);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("CLM-\\d+").matcher(artifactsText);
            assertTrue(m.find(), "Expected CLM-* artifact in Handoff Card: " + artifactsText);
            String firstClaimId = m.group();

            HttpResponse<String> beforeBaseline = http.send(
                    HttpRequest.newBuilder(URI.create(harness.portalBaseUrl() + "/api/claims/" + firstClaimId))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(beforeBaseline.statusCode() == 200, "Expected claim to exist before baseline reset");

            // 2. Check "Reset to Baseline before Run" and run again -> firstClaimId is converged away
            //    before the new run creates a fresh claim, and baseline convergence logs stream live!
            page.getByTestId("baseline-before-run-toggle").check();
            assertThat(page.getByTestId("baseline-before-run-toggle")).isChecked();
            page.getByTestId("run-slice-btn").click();
            assertThat(page.getByTestId("run-banner")).containsText("PASSED");
            assertThat(page.getByTestId("logs-list")).containsText("Baseline convergence completed");

            String secondArtifacts = page.getByTestId("artifacts-list").textContent();
            assertNotNull(secondArtifacts);
            java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("CLM-\\d+").matcher(secondArtifacts);
            assertTrue(m2.find(), "Expected second CLM-* artifact in Handoff Card: " + secondArtifacts);
            String secondClaimId = m2.group();
            assertFalse(firstClaimId.equals(secondClaimId), "Expected fresh claim ID after pre-run baseline");

            HttpResponse<String> firstAfterPreRun = http.send(
                    HttpRequest.newBuilder(URI.create(harness.portalBaseUrl() + "/api/claims/" + firstClaimId))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(firstAfterPreRun.statusCode() == 404, "Expected prior claim to be removed by pre-run baseline");
            HttpResponse<String> secondAfterPreRun = http.send(
                    HttpRequest.newBuilder(URI.create(harness.portalBaseUrl() + "/api/claims/" + secondClaimId))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(secondAfterPreRun.statusCode() == 200, "Expected new claim to exist after run");

            // 3. Click Reset to Baseline -> confirm native <dialog> shows non-secret params and excludes SECRET.
            page.getByTestId("baseline-reset-btn").click();
            Locator dialog = page.getByTestId("baseline-dialog");
            assertThat(dialog).isVisible();
            assertThat(page.getByTestId("baseline-dialog-params")).containsText("CUST-QA-1001");
            String dialogText = page.getByTestId("baseline-dialog-params").textContent();
            assertNotNull(dialogText);
            assertFalse(dialogText.contains(secretToken), "SECRET value must never appear in baseline dialog");
            assertFalse(dialogText.contains("apiToken"), "SECRET key must never appear in baseline dialog");

            // 4. Confirm Reset to Baseline -> verify outcome card + secondClaimId removed from DummyPortalServer.
            page.getByTestId("baseline-confirm-btn").click();
            assertThat(dialog).not().isVisible();
            assertThat(page.getByTestId("baseline-outcome-card")).isVisible();
            assertThat(page.getByTestId("baseline-banner")).containsText("Baseline Reset SUCCEEDED");
            assertThat(page.getByTestId("baseline-artifacts-list")).containsText("1 claims");
            assertThat(page.getByTestId("baseline-logs-list")).containsText("Baseline convergence completed");

            HttpResponse<String> afterBaseline = http.send(
                    HttpRequest.newBuilder(URI.create(harness.portalBaseUrl() + "/api/claims/" + secondClaimId))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(afterBaseline.statusCode() == 404, "Expected claim to be deleted after baseline reset");

            // 5. Reload page -> verify Recent Runs persisted in localStorage with ZERO SECRET leaked.
            page.reload();
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");
            assertThat(page.getByTestId("recent-runs-panel")).isVisible();
            assertThat(page.getByTestId("recent-runs-count")).hasText("2");
            assertThat(page.getByTestId("recent-runs-list"))
                    .containsText("Family travel disruption claim with 3 children");

            String storedJson =
                    (String) page.evaluate("() => window.localStorage.getItem('cucumber-explorer.recentRuns.v1')");
            assertNotNull(storedJson);
            assertTrue(storedJson.contains("CUST-QA-1001"), "Expected non-secret customerId in localStorage");
            assertFalse(storedJson.contains(secretToken), "SECRET value must never be persisted to localStorage");
            assertFalse(storedJson.contains("apiToken"), "SECRET key must never be persisted to localStorage");

            // 6. Switch scenario, then click Load from Recent Runs.
            selectScenario(page, "Basic greeting workflow");
            page.getByTestId("recent-load-btn").first().click();
            assertThat(page.getByTestId("scenario-title"))
                    .hasText("Family travel disruption claim with 3 children");
            assertThat(page.getByTestId("param-input-customerId")).hasValue("CUST-QA-1001");

            // 7. Trigger Reset Baseline from Recent Runs -> opens <dialog> -> confirm succeeds (idempotent!).
            page.getByTestId("recent-baseline-btn").first().click();
            assertThat(dialog).isVisible();
            assertThat(page.getByTestId("baseline-dialog-params")).containsText("CUST-QA-1001");
            page.getByTestId("baseline-confirm-btn").click();
            assertThat(dialog).not().isVisible();
            assertThat(page.getByTestId("baseline-banner")).containsText("Baseline Reset SUCCEEDED");

            // 8. Clear Recent Runs.
            page.getByTestId("recent-clear-btn").click();
            assertThat(page.getByTestId("recent-runs-count")).hasText("0");
        }
    }

    private static void selectScenario(Page page, String scenarioName) {
        page.locator("button.scenario-item", new Page.LocatorOptions().setHasText(scenarioName))
                .first()
                .click();
        assertThat(page.getByTestId("scenario-title")).hasText(scenarioName);
    }

    /**
     * Test-scoped portal wrapper that returns HTTP 500 for a single path suffix to trigger a
     * deterministic mid-run step failure without altering {@code examples/} step definitions.
     */
    private static final class FaultInjectingPortalProxy implements AutoCloseable {

        private final String upstreamBaseUrl;
        private final String failSuffix;
        private final HttpServer server;
        private final ExecutorService executor;
        private final HttpClient httpClient;

        FaultInjectingPortalProxy(String upstreamBaseUrl, String failSuffix) throws IOException {
            this.upstreamBaseUrl = upstreamBaseUrl;
            this.failSuffix = failSuffix;
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            this.executor = Executors.newVirtualThreadPerTaskExecutor();
            this.server.setExecutor(executor);
            this.httpClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();
            this.server.createContext("/", exchange -> {
                try {
                    String path = exchange.getRequestURI().getRawPath();
                    String query = exchange.getRequestURI().getRawQuery();
                    if (path.endsWith(failSuffix)) {
                        byte[] err = "{\"error\":\"injected_fault\"}".getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().set("Content-Type", "application/json");
                        exchange.sendResponseHeaders(500, err.length);
                        try (OutputStream out = exchange.getResponseBody()) {
                            out.write(err);
                        }
                        return;
                    }
                    byte[] body = exchange.getRequestBody().readAllBytes();
                    HttpRequest.Builder req = HttpRequest.newBuilder(
                                    URI.create(upstreamBaseUrl + path + (query != null ? "?" + query : "")))
                            .timeout(Duration.ofSeconds(10))
                            .method(
                                    exchange.getRequestMethod(),
                                    body.length == 0
                                            ? HttpRequest.BodyPublishers.noBody()
                                            : HttpRequest.BodyPublishers.ofByteArray(body));
                    String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
                    if (contentType != null) {
                        req.header("Content-Type", contentType);
                    }
                    HttpResponse<byte[]> resp = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofByteArray());
                    byte[] respBytes = resp.body();
                    exchange.getResponseHeaders().set(
                            "Content-Type",
                            resp.headers().firstValue("Content-Type").orElse("application/octet-stream"));
                    exchange.sendResponseHeaders(resp.statusCode(), respBytes.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(respBytes);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    exchange.sendResponseHeaders(502, -1);
                } finally {
                    exchange.close();
                }
            });
        }

        void start() {
            server.start();
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        @Override
        public void close() {
            server.stop(0);
            executor.shutdownNow();
        }
    }
}
