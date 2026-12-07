package explorer.examples.steps;

import explorer.api.ExplorerContext;
import io.cucumber.java.After;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Existing teardown hook retrofitted with a single 1-line guard so CI always tears down created
 * test data while exploratory Runs preserve state for human inspection by default.
 */
public class TeardownHooks {

    private static final Logger LOG = LoggerFactory.getLogger(TeardownHooks.class);
    private final TestDataContext context;

    public TeardownHooks(TestDataContext context) {
        this.context = context;
    }

    @After(order = 100)
    public void teardownCreatedResources() {
        if (!ExplorerContext.current().isTeardownEnabled()) {
            return;
        }
        for (String resourceId : context.createdResourceIds()) {
            PortalApiClient.delete(context, "/api/teardown/" + resourceId);
            LOG.info("Tore down resource {}", resourceId);
        }
    }
}
