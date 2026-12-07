package explorer.examples.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * Ring 3 automated WCAG 2.1 AA accessibility & keyboard navigation suite across all primary
 * Cucumber Explorer workbench views.
 */
@Tag("e2e")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class ExplorerAccessibilityE2eTest {

    private static final String WCAG_AUDIT_JS = """
            () => {
              const violations = [];

              const isVisible = (el) => {
                if (!el || el.hasAttribute('hidden')) return false;
                const style = window.getComputedStyle(el);
                if (style.display === 'none' || style.visibility === 'hidden') return false;
                const rect = el.getBoundingClientRect();
                return rect.width > 0 || rect.height > 0;
              };

              // 1. Document language & title
              const lang = (document.documentElement.getAttribute('lang') || '').trim();
              if (!lang) violations.push('critical: <html> missing non-empty lang attribute');
              if (!document.title || !document.title.trim()) {
                violations.push('serious: document missing <title>');
              }

              // 2. Semantic landmarks
              for (const tag of ['header', 'main', 'aside', 'footer']) {
                if (!document.querySelector(tag)) {
                  violations.push(`serious: missing required <${tag}> semantic landmark`);
                }
              }

              // 3. Heading hierarchy (at least one h1, no skipped heading levels)
              const headings = Array.from(document.querySelectorAll('h1, h2, h3, h4, h5, h6'))
                .filter(isVisible);
              const h1Count = headings.filter((h) => h.tagName === 'H1').length;
              if (h1Count !== 1) {
                violations.push(`serious: expected exactly 1 visible <h1>, found ${h1Count}`);
              }
              let prevLevel = 0;
              for (const h of headings) {
                const level = Number(h.tagName.substring(1));
                if (prevLevel > 0 && level > prevLevel + 1) {
                  violations.push(`serious: skipped heading level h${prevLevel} -> h${level} (${h.textContent.trim()})`);
                }
                prevLevel = level;
              }

              // 4. Duplicate IDs
              const idCounts = new Map();
              for (const el of document.querySelectorAll('[id]')) {
                const id = el.id;
                idCounts.set(id, (idCounts.get(id) || 0) + 1);
              }
              for (const [id, count] of idCounts.entries()) {
                if (count > 1) {
                  violations.push(`critical: duplicate id="${id}" (${count} occurrences)`);
                }
              }

              // 5. Label associations (<label for="..."> must point to an existing labelable control)
              const labelableTags = new Set(['INPUT', 'SELECT', 'TEXTAREA', 'BUTTON', 'METER', 'OUTPUT', 'PROGRESS']);
              for (const label of document.querySelectorAll('label[for]')) {
                if (!isVisible(label) && !label.classList.contains('sr-only')) continue;
                const targetId = label.getAttribute('for');
                const target = targetId ? document.getElementById(targetId) : null;
                if (!target) {
                  violations.push(`serious: <label for="${targetId}"> targets missing element`);
                } else if (!labelableTags.has(target.tagName)) {
                  violations.push(`serious: <label for="${targetId}"> targets non-labelable <${target.tagName.toLowerCase()}>`);
                }
              }

              // 6. Accessible names on all visible interactive elements
              const hasAccessibleName = (el) => {
                if ((el.getAttribute('aria-label') || '').trim()) return true;
                const labelledBy = (el.getAttribute('aria-labelledby') || '').trim();
                if (labelledBy) {
                  const ref = document.getElementById(labelledBy);
                  if (ref && (ref.textContent || '').trim()) return true;
                }
                if (el.id) {
                  const escaped = CSS.escape(el.id);
                  const assocLabel = document.querySelector(`label[for="${escaped}"]`);
                  if (assocLabel && (assocLabel.textContent || '').trim()) return true;
                }
                if (el.closest('label') && (el.closest('label').textContent || '').trim()) return true;
                if (['BUTTON', 'A'].includes(el.tagName) && (el.textContent || '').trim()) return true;
                return false;
              };

              const controls = document.querySelectorAll('button, a[href], input, select, textarea');
              for (const el of controls) {
                if (!isVisible(el)) continue;
                if (!hasAccessibleName(el)) {
                  const testId = el.getAttribute('data-testid') || el.id || el.tagName;
                  violations.push(`critical: interactive <${el.tagName.toLowerCase()}> (${testId}) missing accessible name`);
                }
              }

              // 7. Non-empty table headers
              for (const th of document.querySelectorAll('table th')) {
                if (!isVisible(th)) continue;
                const text = (th.textContent || '').trim();
                const aria = (th.getAttribute('aria-label') || '').trim();
                if (!text && !aria) {
                  violations.push('serious: visible <th> has empty header text and no aria-label');
                }
              }

              // 8. WCAG AA color contrast (>= 4.5:1) on primary buttons and labels
              const parseRgb = (str) => {
                const m = str.match(/rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)(?:,\\s*([\\d.]+))?\\)/);
                if (!m) return null;
                return { r: Number(m[1]), g: Number(m[2]), b: Number(m[3]), a: m[4] === undefined ? 1 : Number(m[4]) };
              };
              const luminance = ({ r, g, b }) => {
                const toLin = (c) => {
                  const s = c / 255;
                  return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
                };
                return 0.2126 * toLin(r) + 0.7152 * toLin(g) + 0.0722 * toLin(b);
              };
              const contrast = (fg, bg) => {
                const l1 = luminance(fg);
                const l2 = luminance(bg);
                return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
              };
              const effectiveBg = (el) => {
                let cur = el;
                while (cur) {
                  const c = parseRgb(window.getComputedStyle(cur).backgroundColor);
                  if (c && c.a > 0.9) return c;
                  cur = cur.parentElement;
                }
                return { r: 15, g: 17, b: 23, a: 1 };
              };

              for (const selector of ['.btn-primary', '.btn:not(.btn-primary):not(:disabled)', '.param-label', '.version-badge']) {
                const sample = document.querySelector(selector);
                if (!sample || !isVisible(sample)) continue;
                const fg = parseRgb(window.getComputedStyle(sample).color);
                const bg = effectiveBg(sample);
                if (fg && bg) {
                  const ratio = contrast(fg, bg);
                  if (ratio < 4.5) {
                    violations.push(`serious: low contrast ${ratio.toFixed(2)}:1 on "${selector}" (requires >= 4.5:1)`);
                  }
                }
              }

              return violations;
            }
            """;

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
    void primaryWorkbenchViewsPassWcagAuditWithZeroViolations() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

            // View 1: Initial workbench view (Hello Cucumber -> Basic greeting workflow)
            assertZeroWcagViolations(page, "Initial workbench view");

            // View 2: Scenario Outline view (Examples picker + inline overrides)
            page.locator("button.scenario-item", new Page.LocatorOptions().setHasText("Personalized greetings"))
                    .first()
                    .click();
            assertThat(page.getByTestId("example-picker-card")).isVisible();
            assertZeroWcagViolations(page, "Scenario Outline view");

            // View 3: Complex DataTable + DocString + dynamic Run Parameters view
            page.locator(
                            "button.scenario-item",
                            new Page.LocatorOptions().setHasText("Family travel disruption claim with 3 children"))
                    .first()
                    .click();
            assertThat(page.getByTestId("datatable-editor-3")).isVisible();
            assertThat(page.getByTestId("docstring-6")).isVisible();
            assertZeroWcagViolations(page, "DataTable + DocString view");

            // View 4: Post-run Handoff Card + Run Logs view
            page.locator("button.scenario-item", new Page.LocatorOptions().setHasText("Basic greeting workflow"))
                    .first()
                    .click();
            page.getByTestId("run-slice-btn").click();
            assertThat(page.getByTestId("run-banner")).containsText("PASSED");
            assertThat(page.getByTestId("handoff-card")).isVisible();
            assertThat(page.getByTestId("logs-panel")).isVisible();
            assertZeroWcagViolations(page, "Post-run Handoff + Logs view");
        }
    }

    @Test
    void keyboardNavigationTraversesWorkbenchAndSelectsScenario() {
        try (ExplorerE2eHarness.GuardedSession session = harness.newGuardedSession()) {
            Page page = session.page();
            page.navigate(harness.rootUrl());
            assertThat(page.getByTestId("catalog-count")).hasText("6 / 6");

            // Focus catalog search and Tab into the scenario list.
            page.getByTestId("catalog-search").focus();
            assertThat(page.getByTestId("catalog-search")).isFocused();

            // Tab to first scenario, then second scenario ("Personalized greetings"), and press Enter.
            page.keyboard().press("Tab");
            page.keyboard().press("Tab");
            page.keyboard().press("Enter");
            assertThat(page.getByTestId("scenario-title")).hasText("Personalized greetings");

            // Verify Tab traversal reaches multiple distinct interactive controls without a keyboard trap.
            int distinctFocused = 0;
            String previous = "";
            for (int i = 0; i < 15; i++) {
                page.keyboard().press("Tab");
                String activeKey = (String) page.evaluate(
                        "() => { const a = document.activeElement; return a ? (a.getAttribute('data-testid') || a.id || a.tagName) : ''; }");
                if (activeKey != null && !activeKey.isEmpty() && !activeKey.equals(previous)) {
                    distinctFocused++;
                    previous = activeKey;
                }
            }
            assertTrue(
                    distinctFocused >= 6,
                    "Expected keyboard Tab traversal to move across >= 6 interactive controls, got " + distinctFocused);
        }
    }

    @SuppressWarnings("unchecked")
    private static void assertZeroWcagViolations(Page page, String viewName) {
        List<String> violations = (List<String>) page.evaluate(WCAG_AUDIT_JS);
        assertTrue(
                violations.isEmpty(),
                "WCAG audit failed on [" + viewName + "] with " + violations.size() + " violation(s):\n - "
                        + String.join("\n - ", violations));
    }
}
