package explorer.examples.steps;

import explorer.api.ExplorerContext;
import explorer.api.RunContext;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The single zero-invasion bridge class connecting Cucumber Explorer's {@link RunContext} to the
 * existing PicoContainer-injected {@link TestDataContext}.
 */
public class ExplorerBridgeHooks {

    private final TestDataContext context;

    public ExplorerBridgeHooks(TestDataContext context) {
        this.context = context;
    }

    @Before(order = 0)
    public void applyExplorerParameters() {
        RunContext run = ExplorerContext.current();
        if (!run.isActive()) {
            return;
        }
        context.setEnvironment(run.stringParam("environment", "local"));
        context.setMode(run.stringParam("mode", "mocked"));
        List<String> mocks = run.listParam("mockServices", List.of());
        context.setMockServices(mocks);
        run.secretParam("apiToken").ifPresent(secret -> context.setApiToken(secret.reveal()));
        run.stringParam("customerId").filter(v -> !v.isBlank()).ifPresent(context::setCustomerId);
        run.stringParam("spouseCustomerId").filter(v -> !v.isBlank()).ifPresent(context::setSpouseCustomerId);
        context.setPayoutCurrency(run.stringParam("payoutCurrency", "SEK"));

        Map<String, String> childIds = run.paramsWithPrefix("childId.");
        if (!childIds.isEmpty()) {
            context.setChildIds(childIds);
        }

        context.setCorrelationId("exp-" + UUID.randomUUID().toString().substring(0, 8));
    }

    @After(order = Integer.MAX_VALUE)
    public void publishHandoffArtifacts() {
        RunContext run = ExplorerContext.current();
        if (!run.isActive()) {
            return;
        }
        String baseUrl = PortalRuntime.baseUrl();
        run.record("Environment", context.environment());
        run.record("Mode", context.mode());
        run.record("Correlation ID", context.correlationId());
        if ("mocked".equalsIgnoreCase(context.mode()) && !context.mockServices().isEmpty()) {
            run.record("Mocked Services", String.join(", ", context.mockServices()));
        }
        if (context.greetingResponse() != null) {
            run.record("Greeting", context.greetingResponse());
        }
        if (context.loanId() != null) {
            run.record("Loan ID", context.loanId());
            if (context.loanStatus() != null) {
                run.record("Loan Status", context.loanStatus());
            }
            run.recordLink("Open Loan Portal", baseUrl + "/portal/loans/" + context.loanId());
        }
        if (context.claimId() != null) {
            run.record("Claim ID", context.claimId());
            if (context.claimStatus() != null) {
                run.record("Claim Status", context.claimStatus());
            }
            run.recordLink("Open Claim Portal", baseUrl + "/portal/claims/" + context.claimId());
            run.recordLink(
                    "Open Reimbursement Ledger", baseUrl + "/portal/claims/" + context.claimId() + "/reimbursement");
        }
    }
}
