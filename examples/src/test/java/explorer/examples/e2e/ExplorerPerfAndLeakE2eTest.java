package explorer.examples.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.Page;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

/**
 * Ring 3 repeat-cycle memory-leak and interaction responsiveness (INP / long-task) gate
 * running in real headless Chromium with CDP performance metrics.
 */
@Tag("e2e")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class ExplorerPerfAndLeakE2eTest {

    private static final int WARMUP_CYCLES = 2;
    private static final int MEASURED_CYCLES = 15;
    private static final double MAX_INTERACTION_MS = 100.0;
    private static final long MAX_HEAP_GROWTH_BYTES = 16L * 1024L * 1024L;
    private static final int MAX_DOM_NODE_DRIFT = 25;
    private static final int MAX_LISTENER_DRIFT = 10;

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
    @SuppressWarnings("unchecked")
    void repeatCycleScenarioSwitchingAndSseRunsStayWithinMemoryDomAndInpBudgets() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            CDPSession cdp = session.context().newCDPSession(page);
            cdp.send("Performance.enable");
            cdp.send("HeapProfiler.enable");

            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

            // Install PerformanceObserver for long tasks (> 50ms) during interactive UI transitions.
            page.evaluate("""
                    () => {
                      window.__longTasks = [];
                      window.__trackingLongTasks = false;
                      if (typeof PerformanceObserver !== 'undefined') {
                        const obs = new PerformanceObserver((list) => {
                          if (!window.__trackingLongTasks) return;
                          for (const entry of list.getEntries()) {
                            window.__longTasks.push({ name: entry.name, duration: entry.duration });
                          }
                        });
                        try {
                          obs.observe({ entryTypes: ['longtask'] });
                        } catch (ignored) {}
                      }
                    }
                    """);

            // Warm-up cycles to stabilize JIT and caches.
            for (int i = 0; i < WARMUP_CYCLES; i++) {
                runSingleCycle(page, true);
            }

            // Return to baseline scenario and collect GC before recording baseline metrics.
            clearRecentRunsIfPresent(page);
            selectScenario(page, "Basic greeting workflow");
            cdp.send("HeapProfiler.collectGarbage");
            int baselineDomNodes = countDomNodes(page);
            double baselineListeners = readCdpMetric(cdp, "JSEventListeners");
            double baselineHeapBytes = readCdpMetric(cdp, "JSHeapUsedSize");

            double maxInteractionMs = 0.0;

            for (int cycle = 0; cycle < MEASURED_CYCLES; cycle++) {
                page.evaluate("() => { window.__trackingLongTasks = true; }");

                // Measure scenario switch latency (Hello -> Joint Loan).
                double switchToLoanMs = measureClickRenderMs(page, "Joint mortgage application requiring spouse co-signature");
                maxInteractionMs = Math.max(maxInteractionMs, switchToLoanMs);

                // Measure stop-step slice toggle latency (step 4 -> step 5).
                double toggleSliceMs = measureTestIdClickRenderMs(page, "step-stop-btn-4");
                maxInteractionMs = Math.max(maxInteractionMs, toggleSliceMs);
                double toggleSlice5Ms = measureTestIdClickRenderMs(page, "step-stop-btn-5");
                maxInteractionMs = Math.max(maxInteractionMs, toggleSlice5Ms);

                // Measure switch to complex DataTable + DocString scenario.
                double switchToClaimMs = measureClickRenderMs(page, "Family travel disruption claim with 3 children");
                maxInteractionMs = Math.max(maxInteractionMs, switchToClaimMs);

                page.evaluate("() => { window.__trackingLongTasks = false; }");

                // Every 3rd cycle, run a real live SSE execution stream and verify completion.
                if (cycle % 3 == 0) {
                    runSingleCycle(page, true);
                }
            }

            // Return to exact baseline view and force GC.
            clearRecentRunsIfPresent(page);
            selectScenario(page, "Basic greeting workflow");
            cdp.send("HeapProfiler.collectGarbage");

            int finalDomNodes = countDomNodes(page);
            double finalListeners = readCdpMetric(cdp, "JSEventListeners");
            double finalHeapBytes = readCdpMetric(cdp, "JSHeapUsedSize");
            List<Object> longTasks = (List<Object>) page.evaluate("() => window.__longTasks");

            int domDrift = Math.abs(finalDomNodes - baselineDomNodes);
            double listenerDrift = finalListeners - baselineListeners;
            double heapGrowthBytes = finalHeapBytes - baselineHeapBytes;

            assertTrue(
                    domDrift <= MAX_DOM_NODE_DRIFT,
                    String.format(
                            "DOM node count leaked across %d cycles: baseline=%d final=%d drift=%d (limit=%d)",
                            MEASURED_CYCLES, baselineDomNodes, finalDomNodes, domDrift, MAX_DOM_NODE_DRIFT));
            assertTrue(
                    listenerDrift <= MAX_LISTENER_DRIFT,
                    String.format(
                            "JS event listeners leaked across %d cycles: baseline=%.0f final=%.0f drift=%.0f (limit=%d)",
                            MEASURED_CYCLES, baselineListeners, finalListeners, listenerDrift, MAX_LISTENER_DRIFT));
            assertTrue(
                    heapGrowthBytes < MAX_HEAP_GROWTH_BYTES,
                    String.format(
                            "JS heap grew unexpectedly across %d cycles: baseline=%.2fMB final=%.2fMB growth=%.2fMB (limit=%.2fMB)",
                            MEASURED_CYCLES,
                            baselineHeapBytes / (1024.0 * 1024.0),
                            finalHeapBytes / (1024.0 * 1024.0),
                            heapGrowthBytes / (1024.0 * 1024.0),
                            MAX_HEAP_GROWTH_BYTES / (1024.0 * 1024.0)));
            assertTrue(
                    maxInteractionMs < MAX_INTERACTION_MS,
                    String.format(
                            "Interaction responsiveness exceeded budget: max=%.1fms (limit=%.1fms)",
                            maxInteractionMs, MAX_INTERACTION_MS));
            assertTrue(
                    longTasks.isEmpty(),
                    "Detected long tasks (> 50ms) during UI interactions: " + longTasks);

            cdp.detach();
        }
    }

    private static void runSingleCycle(Page page, boolean executeSseRun) {
        selectScenario(page, "Basic greeting workflow");
        if (executeSseRun) {
            page.getByTestId("run-slice-btn").click();
            assertThat(page.getByTestId("run-banner")).containsText("PASSED");
        }
    }

    private static void clearRecentRunsIfPresent(Page page) {
        if (page.getByTestId("recent-clear-btn").isVisible()) {
            page.getByTestId("recent-clear-btn").click();
            assertThat(page.getByTestId("recent-runs-count")).hasText("0");
        }
    }

    private static void selectScenario(Page page, String name) {
        page.locator("button.scenario-item", new Page.LocatorOptions().setHasText(name))
                .first()
                .click();
        assertThat(page.getByTestId("scenario-title")).hasText(name);
    }

    private static double measureClickRenderMs(Page page, String scenarioName) {
        Object elapsed = page.evaluate(
                """
                (name) => new Promise((resolve) => {
                  const buttons = Array.from(document.querySelectorAll('button.scenario-item'));
                  const target = buttons.find((b) => (b.textContent || '').includes(name));
                  const t0 = performance.now();
                  target.click();
                  requestAnimationFrame(() => resolve(performance.now() - t0));
                })
                """,
                scenarioName);
        assertThat(page.getByTestId("scenario-title")).hasText(scenarioName);
        return ((Number) elapsed).doubleValue();
    }

    private static double measureTestIdClickRenderMs(Page page, String testId) {
        Object elapsed = page.evaluate(
                """
                (tid) => new Promise((resolve) => {
                  const target = document.querySelector(`[data-testid="${tid}"]`);
                  const t0 = performance.now();
                  target.click();
                  requestAnimationFrame(() => resolve(performance.now() - t0));
                })
                """,
                testId);
        return ((Number) elapsed).doubleValue();
    }

    private static int countDomNodes(Page page) {
        return ((Number) page.evaluate("() => document.querySelectorAll('*').length")).intValue();
    }

    private static double readCdpMetric(CDPSession cdp, String metricName) {
        JsonObject response = cdp.send("Performance.getMetrics");
        for (JsonElement elem : response.getAsJsonArray("metrics")) {
            JsonObject obj = elem.getAsJsonObject();
            if (metricName.equals(obj.get("name").getAsString())) {
                return obj.get("value").getAsDouble();
            }
        }
        return 0.0;
    }
}
