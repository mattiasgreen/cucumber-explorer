package explorer.examples.steps;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Existing PicoContainer-injected test context shared across step definitions.
 * Intentionally has zero dependency on Cucumber Explorer.
 */
public class TestDataContext {

    public record ChildInput(String name, String age, String relation, String childId) {}

    private String environment = "ci";
    private String mode = "mocked";
    private List<String> mockServices = List.of("credit-bureau", "payout-gateway");
    private String apiToken = "";
    private String correlationId = "corr-" + UUID.randomUUID().toString().substring(0, 8);

    private String customerId = "CUST-CI-001";
    private String spouseCustomerId = "SPOUSE-CI-002";
    private String payoutCurrency = "SEK";
    private Map<String, String> childIds = new LinkedHashMap<>();

    private String greetingResponse;
    private String loanId;
    private String loanStatus;
    private String claimId;
    private String claimStatus;
    private int payoutAmountSek;
    private final List<ChildInput> householdChildren = new ArrayList<>();
    private final List<String> createdResourceIds = new ArrayList<>();

    public String environment() {
        return environment;
    }

    public void setEnvironment(String environment) {
        this.environment = environment;
    }

    public String mode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public List<String> mockServices() {
        return mockServices;
    }

    public void setMockServices(List<String> mockServices) {
        this.mockServices = List.copyOf(mockServices);
    }

    public String apiToken() {
        return apiToken;
    }

    public void setApiToken(String apiToken) {
        this.apiToken = apiToken;
    }

    public String correlationId() {
        return correlationId;
    }

    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    public String customerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public String spouseCustomerId() {
        return spouseCustomerId;
    }

    public void setSpouseCustomerId(String spouseCustomerId) {
        this.spouseCustomerId = spouseCustomerId;
    }

    public String payoutCurrency() {
        return payoutCurrency;
    }

    public void setPayoutCurrency(String payoutCurrency) {
        this.payoutCurrency = payoutCurrency;
    }

    public Map<String, String> childIds() {
        return childIds;
    }

    public void setChildIds(Map<String, String> childIds) {
        this.childIds = new LinkedHashMap<>(childIds);
    }

    public String resolveChildId(String childName, int index) {
        String configured = childIds.get(childName);
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        return "DEP-" + environment.toUpperCase(java.util.Locale.ROOT) + "-" + (index + 1);
    }

    public String greetingResponse() {
        return greetingResponse;
    }

    public void setGreetingResponse(String greetingResponse) {
        this.greetingResponse = greetingResponse;
    }

    public String loanId() {
        return loanId;
    }

    public void setLoanId(String loanId) {
        this.loanId = loanId;
    }

    public String loanStatus() {
        return loanStatus;
    }

    public void setLoanStatus(String loanStatus) {
        this.loanStatus = loanStatus;
    }

    public String claimId() {
        return claimId;
    }

    public void setClaimId(String claimId) {
        this.claimId = claimId;
    }

    public String claimStatus() {
        return claimStatus;
    }

    public void setClaimStatus(String claimStatus) {
        this.claimStatus = claimStatus;
    }

    public int payoutAmountSek() {
        return payoutAmountSek;
    }

    public void setPayoutAmountSek(int payoutAmountSek) {
        this.payoutAmountSek = payoutAmountSek;
    }

    public List<ChildInput> householdChildren() {
        return householdChildren;
    }

    public void addHouseholdChild(ChildInput child) {
        householdChildren.add(child);
    }

    public List<String> createdResourceIds() {
        return createdResourceIds;
    }

    public void trackResource(String resourceId) {
        createdResourceIds.add(resourceId);
    }
}
