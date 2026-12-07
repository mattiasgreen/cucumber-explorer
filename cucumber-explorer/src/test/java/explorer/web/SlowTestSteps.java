package explorer.web;

import io.cucumber.java.en.Given;

/**
 * Test-only Cucumber step definition used by {@link ExplorerHttpServerTest} to verify
 * SSE keepalive comments, concurrency 429 saturation, and clean worker interruption on cancel.
 */
public final class SlowTestSteps {

    @Given("a slow explorer step waits for interruption")
    public void waitForInterruption() throws InterruptedException {
        Thread.sleep(10_000);
    }
}
