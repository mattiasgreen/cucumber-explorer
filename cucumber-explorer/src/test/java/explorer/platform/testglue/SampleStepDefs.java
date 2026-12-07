package explorer.platform.testglue;

import explorer.api.ExplorerContext;
import explorer.api.ExplorerLogBridge;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

/**
 * Real Cucumber-JVM step definitions exercising RunContext parameters, Artifacts,
 * WriteEvent/ExplorerLogBridge streaming, child virtual-thread inheritance, and failures.
 */
public final class SampleStepDefs {

    private final TestWorld world;

    public SampleStepDefs(TestWorld world) {
        this.world = world;
    }

    @Given("a customer {string} is created")
    public void customerIsCreated(String name) {
        String env = ExplorerContext.current().stringParam("env", "local");
        String id = name + "-" + env;
        world.setCustomerId(id);
        ExplorerContext.current().record("Customer ID", id);
        ExplorerContext.current().recordLink("Customer Portal", "https://example.test/customers/" + id);
        ExplorerContext.current().log("created " + id);
        ExplorerLogBridge.emit("DEBUG", "SampleStepDefs", "bridge-log:" + id);
    }

    @When("a child virtual thread logs for the customer")
    public void childVirtualThreadLogs() throws InterruptedException {
        Thread child = Thread.ofVirtual().start(() -> {
            ExplorerContext.current().record("Child Saw", world.customerId());
            ExplorerLogBridge.emit("INFO", "ChildThread", "child-log:" + world.customerId());
        });
        child.join(5_000);
    }

    @When("a step fails midway with {string}")
    public void stepFailsMidway(String reason) {
        ExplorerContext.current().record("Partial Artifact", world.customerId());
        throw new AssertionError(reason);
    }

    @Then("the customer setup is complete")
    public void setupComplete() {
        ExplorerContext.current().log("complete:" + world.customerId());
    }
}
