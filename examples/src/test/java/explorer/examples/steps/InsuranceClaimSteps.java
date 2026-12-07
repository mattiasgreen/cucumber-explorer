package explorer.examples.steps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;
import io.cucumber.java.en.And;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Untouched step definitions for {@code 03-insurance-claim.feature}.
 * Never imports {@code ExplorerContext}.
 */
public class InsuranceClaimSteps {

    private static final Logger LOG = LoggerFactory.getLogger(InsuranceClaimSteps.class);
    private final TestDataContext context;
    private Scenario scenario;

    public InsuranceClaimSteps(TestDataContext context) {
        this.context = context;
    }

    @Before
    public void bindScenario(Scenario scenario) {
        this.scenario = scenario;
    }

    @Given("the claims platform is available")
    public void theClaimsPlatformIsAvailable() {
        HttpResponse<String> response = PortalApiClient.get(context, "/health");
        assertEquals(200, response.statusCode());
        LOG.info("Claims platform available (currency={})", context.payoutCurrency());
    }

    @Given("the policyholder has an active family travel policy")
    public void thePolicyholderHasAnActiveFamilyTravelPolicy() {
        assertNotNull(context.customerId());
        scenario.log("Active family travel policy for policyholder " + context.customerId());
    }

    @And("the household includes the following insured children:")
    public void theHouseholdIncludesTheFollowingInsuredChildren(DataTable table) {
        List<Map<String, String>> rows = table.asMaps(String.class, String.class);
        for (int i = 0; i < rows.size(); i++) {
            Map<String, String> row = rows.get(i);
            String name = row.getOrDefault("name", "Child" + (i + 1));
            String age = row.getOrDefault("age", "0");
            String relation = row.getOrDefault("relation", "child");
            String childId = context.resolveChildId(name, i);
            context.addHouseholdChild(new TestDataContext.ChildInput(name, age, relation, childId));
        }
        LOG.info("Registered {} insured children in household context", context.householdChildren().size());
    }

    @When("the policyholder files a medical expense claim for all household members")
    public void thePolicyholderFilesAMedicalExpenseClaimForAllHouseholdMembers() {
        fileClaim("medical-expense");
    }

    @When("the policyholder files a delayed-baggage claim for all household members")
    public void thePolicyholderFilesADelayedBaggageClaimForAllHouseholdMembers() {
        fileClaim("delayed-baggage");
    }

    @And("support requests receipts for the claim")
    public void supportRequestsReceiptsForTheClaim() {
        HttpResponse<String> response =
                PortalApiClient.postForm(context, "/api/claims/" + context.claimId() + "/request-receipts", Map.of());
        assertEquals(200, response.statusCode());
        context.setClaimStatus(PortalApiClient.extractJsonString(response.body(), "status"));
    }

    @And("the policyholder uploads receipts totaling {int} SEK with summary:")
    public void thePolicyholderUploadsReceiptsTotalingSekWithSummary(int amountSek, String docString) {
        HttpResponse<String> response = PortalApiClient.postForm(
                context,
                "/api/claims/" + context.claimId() + "/receipts",
                Map.of(
                        "amountSek", Integer.toString(amountSek),
                        "summary", docString));
        assertEquals(200, response.statusCode());
        context.setClaimStatus(PortalApiClient.extractJsonString(response.body(), "status"));
        context.setPayoutAmountSek(amountSek);
        scenario.log("Uploaded receipts totaling " + amountSek + " SEK");
    }

    @And("the spouse co-signs the family reimbursement declaration")
    public void theSpouseCoSignsTheFamilyReimbursementDeclaration() {
        HttpResponse<String> response = PortalApiClient.postForm(
                context,
                "/api/claims/" + context.claimId() + "/co-sign",
                Map.of("spouseCustomerId", context.spouseCustomerId()));
        assertEquals(200, response.statusCode());
        context.setClaimStatus(PortalApiClient.extractJsonString(response.body(), "status"));
    }

    @And("claims operations approves the reimbursement payout")
    public void claimsOperationsApprovesTheReimbursementPayout() {
        HttpResponse<String> response = PortalApiClient.postForm(
                context,
                "/api/claims/" + context.claimId() + "/approve-payout",
                Map.of("payoutCurrency", context.payoutCurrency()));
        assertEquals(200, response.statusCode());
        context.setClaimStatus(PortalApiClient.extractJsonString(response.body(), "status"));
        context.setPayoutAmountSek(PortalApiClient.extractJsonInt(response.body(), "payoutAmountSek"));
    }

    @Then("the reimbursement ledger shows a completed payout of {int} SEK")
    public void theReimbursementLedgerShowsACompletedPayoutOfSek(int expectedAmount) {
        HttpResponse<String> response = PortalApiClient.get(context, "/api/claims/" + context.claimId());
        assertEquals(200, response.statusCode());
        assertEquals("PAYOUT_COMPLETED", PortalApiClient.extractJsonString(response.body(), "status"));
        assertEquals(expectedAmount, PortalApiClient.extractJsonInt(response.body(), "payoutAmountSek"));
    }

    private void fileClaim(String claimType) {
        String encodedChildren = context.householdChildren().stream()
                .map(c -> c.name() + "|" + c.age() + "|" + c.relation() + "|" + c.childId())
                .collect(Collectors.joining(";"));
        HttpResponse<String> response = PortalApiClient.postForm(
                context,
                "/api/claims",
                Map.of(
                        "claimType", claimType,
                        "policyholderId", context.customerId(),
                        "children", encodedChildren));
        assertEquals(201, response.statusCode());
        String claimId = PortalApiClient.extractJsonString(response.body(), "id");
        context.setClaimId(claimId);
        context.setClaimStatus(PortalApiClient.extractJsonString(response.body(), "status"));
        context.trackResource(claimId);
        scenario.log("Filed claim " + claimId + " (" + claimType + ")");
    }
}
