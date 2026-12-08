package explorer.examples.portal;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight in-process HTTP API and HTML portal server using only JDK {@link HttpServer}.
 */
public final class DummyPortalServer implements AutoCloseable {

    private final PortalStore store = new PortalStore();
    private final HttpServer server;
    private final ExecutorService executor;

    public DummyPortalServer(String bindHost, int port) throws IOException {
        this.server = HttpServer.create(new InetSocketAddress(bindHost, port), 0);
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
        this.server.setExecutor(executor);
        this.server.createContext("/", this::handleRequest);
    }

    public void start() {
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public String baseUrl() {
        String host = server.getAddress().getHostString();
        String visibleHost = "0.0.0.0".equals(host) ? "127.0.0.1" : host;
        return "http://" + visibleHost + ":" + port();
    }

    public PortalStore store() {
        return store;
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void handleRequest(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            if (!dispatchRootOrPortal(exchange, method, path)) {
                dispatchApi(exchange, method, path);
            }
        } catch (IllegalArgumentException ex) {
            PortalHttpCodec.sendJson(
                    exchange, 400, "{\"error\":\"" + PortalHttpCodec.escapeJson(String.valueOf(ex.getMessage())) + "\"}");
        } finally {
            exchange.close();
        }
    }

    private boolean dispatchRootOrPortal(HttpExchange exchange, String method, String path) throws IOException {
        if (!"GET".equals(method)) {
            return false;
        }
        if ("/".equals(path)) {
            PortalHttpCodec.sendHtml(exchange, 200, PortalHtmlRenderer.renderIndex(store.listLoans(), store.listClaims()));
            return true;
        }
        if ("/health".equals(path)) {
            PortalHttpCodec.sendJson(exchange, 200, "{\"status\":\"UP\"}");
            return true;
        }
        if (path.startsWith("/portal/")) {
            handlePortal(exchange, path);
            return true;
        }
        return false;
    }

    private void dispatchApi(HttpExchange exchange, String method, String path) throws IOException {
        if (path.startsWith("/api/greetings")) {
            handleGreeting(exchange);
        } else if (path.startsWith("/api/loans")) {
            handleLoansApi(exchange, method, path);
        } else if (path.startsWith("/api/claims")) {
            handleClaimsApi(exchange, method, path);
        } else if ("DELETE".equals(method) && path.startsWith("/api/teardown/")) {
            handleTeardown(exchange, path.substring("/api/teardown/".length()));
        } else if ("POST".equals(method) && "/api/teardown-by-identities".equals(path)) {
            handleTeardownByIdentities(exchange);
        } else {
            PortalHttpCodec.sendJson(exchange, 404, "{\"error\":\"not_found\"}");
        }
    }

    private void handleGreeting(HttpExchange exchange) throws IOException {
        Map<String, String> query = PortalHttpCodec.parseForm(exchange.getRequestURI().getRawQuery());
        PortalStore.RequestMeta meta = PortalHttpCodec.extractMeta(exchange);
        String greeting = store.formatGreeting(query.getOrDefault("name", "World"), query.getOrDefault("lang", "en"));
        String json = "{\"greeting\":\""
                + PortalHttpCodec.escapeJson(greeting)
                + "\",\"correlationId\":\""
                + PortalHttpCodec.escapeJson(meta.correlationId())
                + "\",\"mode\":\""
                + PortalHttpCodec.escapeJson(meta.mode())
                + "\"}";
        PortalHttpCodec.sendJson(exchange, 200, json);
    }

    private void handleLoansApi(HttpExchange exchange, String method, String path) throws IOException {
        PortalStore.RequestMeta meta = PortalHttpCodec.extractMeta(exchange);
        if ("POST".equals(method) && "/api/loans".equals(path)) {
            Map<String, String> body = PortalHttpCodec.parseForm(PortalHttpCodec.readBody(exchange));
            int amount = Integer.parseInt(body.getOrDefault("amountSek", "0"));
            boolean joint = Boolean.parseBoolean(body.getOrDefault("joint", "false"));
            String customerId = body.getOrDefault("customerId", "CUST-DEFAULT");
            PortalStore.LoanRecord created = store.createLoan(amount, joint, customerId, meta);
            PortalHttpCodec.sendJson(exchange, 201, PortalHttpCodec.loanJson(created));
            return;
        }
        String[] parts = path.substring("/api/loans/".length()).split("/", -1);
        if ("GET".equals(method) && parts.length == 1) {
            Optional<PortalStore.LoanRecord> found = store.findLoan(parts[0]);
            if (found.isEmpty()) {
                PortalHttpCodec.sendJson(exchange, 404, "{\"error\":\"loan_not_found\"}");
                return;
            }
            PortalHttpCodec.sendJson(exchange, 200, PortalHttpCodec.loanJson(found.get()));
            return;
        }
        if ("POST".equals(method) && parts.length == 2) {
            handleLoanAction(exchange, parts[0], parts[1], meta);
            return;
        }
        PortalHttpCodec.sendJson(exchange, 404, "{\"error\":\"unknown_loan_endpoint\"}");
    }

    private void handleLoanAction(
            HttpExchange exchange, String loanId, String action, PortalStore.RequestMeta meta) throws IOException {
        Map<String, String> body = PortalHttpCodec.parseForm(PortalHttpCodec.readBody(exchange));
        Optional<PortalStore.LoanRecord> updated = switch (action) {
            case "credit-check" -> {
                String actor = body.getOrDefault("actor", "primary");
                yield store.updateLoan(
                        loanId,
                        "CREDIT_CHECKED_" + actor.toUpperCase(Locale.ROOT),
                        "",
                        "Completed automated credit check for " + actor,
                        meta);
            }
            case "underwriting" -> store.updateLoan(
                    loanId, "UNDERWRITING_REVIEW", "", "Entered underwriting review", meta);
            case "co-sign-invite" -> store.updateLoan(
                    loanId, "AWAITING_SPOUSE_SIGNATURE", "", "Sent co-signature invitation to spouse", meta);
            case "co-sign" -> {
                String spouseId = body.getOrDefault("spouseCustomerId", "SPOUSE-DEFAULT");
                yield store.updateLoan(
                        loanId, "SPOUSE_SIGNED", spouseId, "Spouse " + spouseId + " signed joint loan agreement", meta);
            }
            case "approve" -> store.updateLoan(
                    loanId, "APPROVED_FOR_DISBURSEMENT", "", "Approved joint loan for disbursement", meta);
            default -> Optional.empty();
        };
        if (updated.isEmpty()) {
            PortalHttpCodec.sendJson(exchange, 404, "{\"error\":\"loan_or_action_not_found\"}");
            return;
        }
        PortalHttpCodec.sendJson(exchange, 200, PortalHttpCodec.loanJson(updated.get()));
    }

    private void handleClaimsApi(HttpExchange exchange, String method, String path) throws IOException {
        PortalStore.RequestMeta meta = PortalHttpCodec.extractMeta(exchange);
        if ("POST".equals(method) && "/api/claims".equals(path)) {
            Map<String, String> body = PortalHttpCodec.parseForm(PortalHttpCodec.readBody(exchange));
            String claimType = body.getOrDefault("claimType", "general");
            String policyholderId = body.getOrDefault("policyholderId", "CUST-DEFAULT");
            List<PortalStore.ChildBinding> children = PortalHttpCodec.parseChildren(body.getOrDefault("children", ""));
            PortalStore.ClaimRecord created = store.createClaim(claimType, policyholderId, children, meta);
            PortalHttpCodec.sendJson(exchange, 201, PortalHttpCodec.claimJson(created));
            return;
        }
        String[] parts = path.substring("/api/claims/".length()).split("/", -1);
        if ("GET".equals(method) && parts.length == 1) {
            Optional<PortalStore.ClaimRecord> found = store.findClaim(parts[0]);
            if (found.isEmpty()) {
                PortalHttpCodec.sendJson(exchange, 404, "{\"error\":\"claim_not_found\"}");
                return;
            }
            PortalHttpCodec.sendJson(exchange, 200, PortalHttpCodec.claimJson(found.get()));
            return;
        }
        if ("POST".equals(method) && parts.length == 2) {
            handleClaimAction(exchange, parts[0], parts[1], meta);
            return;
        }
        PortalHttpCodec.sendJson(exchange, 404, "{\"error\":\"unknown_claim_endpoint\"}");
    }

    private void handleClaimAction(
            HttpExchange exchange, String claimId, String action, PortalStore.RequestMeta meta) throws IOException {
        Map<String, String> body = PortalHttpCodec.parseForm(PortalHttpCodec.readBody(exchange));
        Optional<PortalStore.ClaimRecord> updated = switch (action) {
            case "request-receipts" -> store.requestReceipts(claimId, meta);
            case "receipts" -> store.uploadReceipts(
                    claimId,
                    Integer.parseInt(body.getOrDefault("amountSek", "0")),
                    body.getOrDefault("summary", ""),
                    meta);
            case "co-sign" -> store.coSignClaim(
                    claimId, body.getOrDefault("spouseCustomerId", "SPOUSE-DEFAULT"), meta);
            case "approve-payout" -> store.approveClaimPayout(
                    claimId, body.getOrDefault("payoutCurrency", "SEK"), meta);
            default -> Optional.empty();
        };
        if (updated.isEmpty()) {
            PortalHttpCodec.sendJson(exchange, 404, "{\"error\":\"claim_or_action_not_found\"}");
            return;
        }
        PortalHttpCodec.sendJson(exchange, 200, PortalHttpCodec.claimJson(updated.get()));
    }

    private void handleTeardown(HttpExchange exchange, String resourceId) throws IOException {
        boolean removed = store.teardown(resourceId, PortalHttpCodec.extractMeta(exchange));
        PortalHttpCodec.sendJson(exchange, removed ? 200 : 404, "{\"tornDown\":" + removed + "}");
    }

    private void handleTeardownByIdentities(HttpExchange exchange) throws IOException {
        Map<String, String> body = PortalHttpCodec.parseForm(PortalHttpCodec.readBody(exchange));
        String raw = body.getOrDefault("identities", "");
        Set<String> ids = raw.isBlank() ? Set.of() : Set.of(raw.split(","));
        PortalStore.TeardownCounts counts = store.teardownByIdentities(ids);
        String json = "{\"removedLoans\":" + counts.removedLoans()
                + ",\"removedClaims\":" + counts.removedClaims() + "}";
        PortalHttpCodec.sendJson(exchange, 200, json);
    }

    private void handlePortal(HttpExchange exchange, String path) throws IOException {
        if (path.startsWith("/portal/loans/")) {
            Optional<PortalStore.LoanRecord> found = store.findLoan(path.substring("/portal/loans/".length()));
            if (found.isEmpty()) {
                PortalHttpCodec.sendHtml(exchange, 404, "<h1>Loan Not Found</h1>");
                return;
            }
            PortalHttpCodec.sendHtml(exchange, 200, PortalHtmlRenderer.renderLoanPage(found.get()));
            return;
        }
        if (path.startsWith("/portal/claims/")) {
            String[] parts = path.substring("/portal/claims/".length()).split("/", -1);
            Optional<PortalStore.ClaimRecord> found = store.findClaim(parts[0]);
            if (found.isEmpty()) {
                PortalHttpCodec.sendHtml(exchange, 404, "<h1>Claim Not Found</h1>");
                return;
            }
            String html = parts.length == 2 && "reimbursement".equals(parts[1])
                    ? PortalHtmlRenderer.renderReimbursementPage(found.get())
                    : PortalHtmlRenderer.renderClaimPage(found.get());
            PortalHttpCodec.sendHtml(exchange, 200, html);
            return;
        }
        PortalHttpCodec.sendHtml(exchange, 404, "<h1>Not Found</h1>");
    }
}
