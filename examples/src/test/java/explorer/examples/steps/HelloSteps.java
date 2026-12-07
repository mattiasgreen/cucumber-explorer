package explorer.examples.steps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.cucumber.java.Before;
import io.cucumber.java.Scenario;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Untouched step definitions for {@code 01-hello-cucumber.feature}.
 * Never imports {@code ExplorerContext}.
 */
public class HelloSteps {

    private static final Logger LOG = LoggerFactory.getLogger(HelloSteps.class);
    private final TestDataContext context;
    private Scenario scenario;

    public HelloSteps(TestDataContext context) {
        this.context = context;
    }

    @Before
    public void bindScenario(Scenario scenario) {
        this.scenario = scenario;
    }

    @Given("the greeting service is reachable")
    public void theGreetingServiceIsReachable() {
        HttpResponse<String> response = PortalApiClient.get(context, "/health");
        assertEquals(200, response.statusCode());
        LOG.info("Greeting service healthy at {}", PortalRuntime.baseUrl());
    }

    @When("a greeting is requested for {string}")
    public void aGreetingIsRequestedFor(String name) {
        aGreetingIsRequestedForInLanguage(name, "en");
    }

    @When("a greeting is requested for {string} in language {string}")
    public void aGreetingIsRequestedForInLanguage(String name, String lang) {
        String path = "/api/greetings?name=" + PortalApiClient.encode(name) + "&lang=" + PortalApiClient.encode(lang);
        HttpResponse<String> response = PortalApiClient.get(context, path);
        assertEquals(200, response.statusCode());
        String greeting = PortalApiClient.extractJsonString(response.body(), "greeting");
        context.setGreetingResponse(greeting);
        scenario.log("Received greeting: " + greeting);
    }

    @Then("the greeting response contains {string}")
    public void theGreetingResponseContains(String expected) {
        assertTrue(
                context.greetingResponse() != null && context.greetingResponse().contains(expected),
                "Expected greeting to contain '" + expected + "' but was '" + context.greetingResponse() + "'");
    }
}
