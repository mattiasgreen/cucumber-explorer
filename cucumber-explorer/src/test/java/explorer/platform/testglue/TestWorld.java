package explorer.platform.testglue;

/**
 * Per-Run PicoContainer-injected state object verifying isolated DI instantiation
 * with zero static mutable state across concurrent Cucumber-JVM Runs.
 */
public final class TestWorld {

    private String customerId = "";
    private boolean tornDown = false;

    public String customerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public boolean isTornDown() {
        return tornDown;
    }

    public void markTornDown() {
        this.tornDown = true;
    }
}
