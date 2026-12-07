package explorer.examples.steps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.cucumber.java.Before;
import io.cucumber.java.Scenario;
import io.cucumber.java.en.And;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Untouched step definitions for {@code 02-loan-application.feature}.
 * Never imports {@code ExplorerContext}.
 */
public class LoanSteps {

    private static final Logger LOG = LoggerFactory.getLogger(LoanSteps.class);
    private final TestDataContext context;
    private Scenario scenario;

    public LoanSteps(TestDataContext context) {
        this.context = context;
    }

    @Before
    public void bindScenario(Scenario scenario) {
        this.scenario = scenario;
    }

    @Given("the loan origination API is ready")
    public void theLoanOriginationApiIsReady() {
        HttpResponse<String> response = PortalApiClient.get(context, "/health");
        assertEquals(200, response.statusCode());
        LOG.info("Loan origination API ready for environment={}", context.environment());
    }

    @Given("the primary applicant has an active profile")
    public void thePrimaryApplicantHasAnActiveProfile() {
        assertNotNull(context.customerId());
        scenario.log("Using primary applicant profile: " + context.customerId());
    }

    @When("the primary applicant submits a loan application for {int} SEK")
    public void thePrimaryApplicantSubmitsALoanApplicationFor(int amountSek) {
        submitLoan(amountSek, false);
    }

    @When("the primary applicant submits a joint loan application for {int} SEK")
    public void thePrimaryApplicantSubmitsAJointLoanApplicationFor(int amountSek) {
        submitLoan(amountSek, true);
    }

    @And("an automated credit check completes for the primary applicant")
    public void anAutomatedCreditCheckCompletesForThePrimaryApplicant() {
        runCreditCheck("primary");
    }

    @Then("the loan application enters underwriting review")
    public void theLoanApplicationEntersUnderwritingReview() {
        HttpResponse<String> response =
                PortalApiClient.postForm(context, "/api/loans/" + context.loanId() + "/underwriting", Map.of());
        assertEquals(200, response.statusCode());
        String status = PortalApiClient.extractJsonString(response.body(), "status");
        context.setLoanStatus(status);
        assertEquals("UNDERWRITING_REVIEW", status);
    }

    @And("a co-signature invitation is sent to the spouse")
    public void aCoSignatureInvitationIsSentToTheSpouse() {
        HttpResponse<String> response =
                PortalApiClient.postForm(context, "/api/loans/" + context.loanId() + "/co-sign-invite", Map.of());
        assertEquals(200, response.statusCode());
        context.setLoanStatus(PortalApiClient.extractJsonString(response.body(), "status"));
        scenario.log("Co-signature invitation sent for spouse " + context.spouseCustomerId());
    }

    @And("the spouse signs the joint loan agreement")
    public void theSpouseSignsTheJointLoanAgreement() {
        HttpResponse<String> response = PortalApiClient.postForm(
                context,
                "/api/loans/" + context.loanId() + "/co-sign",
                Map.of("spouseCustomerId", context.spouseCustomerId()));
        assertEquals(200, response.statusCode());
        context.setLoanStatus(PortalApiClient.extractJsonString(response.body(), "status"));
        LOG.info("Spouse {} co-signed loan {}", context.spouseCustomerId(), context.loanId());
    }

    @And("an automated credit check completes for the spouse")
    public void anAutomatedCreditCheckCompletesForTheSpouse() {
        runCreditCheck("spouse");
    }

    @Then("the joint loan application is approved for disbursement")
    public void theJointLoanApplicationIsApprovedForDisbursement() {
        HttpResponse<String> response =
                PortalApiClient.postForm(context, "/api/loans/" + context.loanId() + "/approve", Map.of());
        assertEquals(200, response.statusCode());
        String status = PortalApiClient.extractJsonString(response.body(), "status");
        context.setLoanStatus(status);
        assertEquals("APPROVED_FOR_DISBURSEMENT", status);
    }

    private void submitLoan(int amountSek, boolean joint) {
        HttpResponse<String> response = PortalApiClient.postForm(
                context,
                "/api/loans",
                Map.of(
                        "amountSek", Integer.toString(amountSek),
                        "joint", Boolean.toString(joint),
                        "customerId", context.customerId()));
        assertEquals(201, response.statusCode());
        String loanId = PortalApiClient.extractJsonString(response.body(), "id");
        String status = PortalApiClient.extractJsonString(response.body(), "status");
        context.setLoanId(loanId);
        context.setLoanStatus(status);
        context.trackResource(loanId);
        scenario.log("Created loan " + loanId + " (" + amountSek + " SEK, joint=" + joint + ")");
    }

    private void runCreditCheck(String actor) {
        HttpResponse<String> response = PortalApiClient.postForm(
                context, "/api/loans/" + context.loanId() + "/credit-check", Map.of("actor", actor));
        assertEquals(200, response.statusCode());
        context.setLoanStatus(PortalApiClient.extractJsonString(response.body(), "status"));
    }
}
