package explorer.platform.testglue;

import explorer.api.ExplorerContext;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;

/**
 * Reference bridge hook demonstrating Teardown opt-out ({@code false} vs {@code true})
 * and Cucumber {@code Scenario.log(...)} ({@code WriteEvent}) streaming.
 */
public final class ExplorerBridgeHooks {

    private final TestWorld world;

    public ExplorerBridgeHooks(TestWorld world) {
        this.world = world;
    }

    @Before
    public void before(Scenario scenario) {
        scenario.log("before-hook:" + scenario.getName());
    }

    @After
    public void after(Scenario scenario) {
        if (!ExplorerContext.current().isTeardownEnabled()) {
            ExplorerContext.current().log("teardown-skipped");
            return;
        }
        world.markTornDown();
        ExplorerContext.current().record("Teardown", "executed");
        ExplorerContext.current().log("teardown-executed");
    }
}
