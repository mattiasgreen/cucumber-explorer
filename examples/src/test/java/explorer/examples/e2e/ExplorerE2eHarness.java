package explorer.examples.e2e;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import explorer.RunningExplorer;
import explorer.examples.ExplorerMain;
import explorer.examples.portal.DummyPortalServer;
import explorer.examples.steps.PortalRuntime;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Shared Ring 3 Playwright E2E harness that boots the real {@code examples/}
 * {@link DummyPortalServer}, {@link RunningExplorer}, and {@link SubpathReverseProxy},
 * and attaches fail-loud console/pageerror/404/5xx guards to every opened {@link Page}.
 */
final class ExplorerE2eHarness implements AutoCloseable {

    private final DummyPortalServer portal;
    private final RunningExplorer explorer;
    private final SubpathReverseProxy subpathProxy;
    private final Playwright playwright;
    private final Browser browser;

    ExplorerE2eHarness() throws IOException {
        this.portal = new DummyPortalServer("127.0.0.1", 0);
        this.portal.start();
        PortalRuntime.useExternalServer(this.portal.baseUrl());

        this.explorer = ExplorerMain.configureBuilder().port(0).start();
        this.subpathProxy = new SubpathReverseProxy("/explorer", this.explorer.baseUrl());
        this.subpathProxy.start();

        this.playwright = Playwright.create();
        this.browser = this.playwright
                .chromium()
                .launch(new BrowserType.LaunchOptions().setHeadless(true));
    }

    String rootUrl() {
        return explorer.baseUrl() + "/";
    }

    String subpathUrl() {
        return subpathProxy.subpathBaseUrl();
    }

    String portalBaseUrl() {
        return portal.baseUrl();
    }

    GuardedSession newGuardedSession() {
        BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                .setViewportSize(1440, 900)
                .setPermissions(List.of("clipboard-read", "clipboard-write")));
        Page page = context.newPage();
        page.setDefaultTimeout(15_000);
        return new GuardedSession(context, page);
    }

    @Override
    public void close() {
        try {
            browser.close();
        } finally {
            try {
                playwright.close();
            } finally {
                try {
                    subpathProxy.close();
                } finally {
                    try {
                        explorer.close();
                    } finally {
                        portal.close();
                    }
                }
            }
        }
    }

    /**
     * Wraps a {@link BrowserContext} and {@link Page} with fail-loud listeners for
     * {@code console.error}, uncaught {@code pageerror}, and any HTTP {@code 404} or {@code 5xx} response.
     */
    static final class GuardedSession implements AutoCloseable {

        private final BrowserContext context;
        private final Page page;
        private final List<String> consoleErrors = Collections.synchronizedList(new ArrayList<>());
        private final List<String> pageErrors = Collections.synchronizedList(new ArrayList<>());
        private final List<String> badResponses = Collections.synchronizedList(new ArrayList<>());

        GuardedSession(BrowserContext context, Page page) {
            this.context = context;
            this.page = page;
            attachGuards(page);
            context.onPage(this::attachGuards);
        }

        private void attachGuards(Page target) {
            target.onConsoleMessage(msg -> {
                if ("error".equalsIgnoreCase(msg.type())) {
                    consoleErrors.add(msg.text());
                }
            });
            target.onPageError(pageErrors::add);
            target.onResponse(resp -> {
                int status = resp.status();
                if (status == 404 || status >= 500) {
                    badResponses.add(status + " " + resp.request().method() + " " + resp.url());
                }
            });
        }

        BrowserContext context() {
            return context;
        }

        Page page() {
            return page;
        }

        void assertNoClientErrors() {
            assertTrue(
                    consoleErrors.isEmpty(),
                    "Expected zero console.error messages, but found: " + consoleErrors);
            assertTrue(
                    pageErrors.isEmpty(),
                    "Expected zero uncaught pageerror exceptions, but found: " + pageErrors);
            assertTrue(
                    badResponses.isEmpty(),
                    "Expected zero HTTP 404/5xx responses, but found: " + badResponses);
        }

        @Override
        public void close() {
            try {
                assertNoClientErrors();
            } finally {
                context.close();
            }
        }
    }
}
