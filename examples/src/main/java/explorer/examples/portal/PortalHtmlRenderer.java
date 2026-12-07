package explorer.examples.portal;

import java.util.List;

/**
 * Pure HTML renderer for the self-contained examples portal views.
 */
final class PortalHtmlRenderer {

    private PortalHtmlRenderer() {}

    static String renderIndex(List<PortalStore.LoanRecord> loans, List<PortalStore.ClaimRecord> claims) {
        StringBuilder body = new StringBuilder();
        body.append("<h1>Examples Portal</h1>");
        body.append("<p>In-process dummy application backing Cucumber Explorer Handoff Card links.</p>");
        body.append("<h2>Loans (").append(loans.size()).append(")</h2><ul>");
        for (PortalStore.LoanRecord loan : loans) {
            body.append("<li><a href=\"/portal/loans/")
                    .append(escapeHtml(loan.id()))
                    .append("\">")
                    .append(escapeHtml(loan.id()))
                    .append("</a> — ")
                    .append(escapeHtml(loan.status()))
                    .append(" (")
                    .append(loan.amountSek())
                    .append(" SEK)</li>");
        }
        body.append("</ul><h2>Insurance Claims (").append(claims.size()).append(")</h2><ul>");
        for (PortalStore.ClaimRecord claim : claims) {
            body.append("<li><a href=\"/portal/claims/")
                    .append(escapeHtml(claim.id()))
                    .append("\">")
                    .append(escapeHtml(claim.id()))
                    .append("</a> — ")
                    .append(escapeHtml(claim.status()))
                    .append(" (")
                    .append(escapeHtml(claim.claimType()))
                    .append(")</li>");
        }
        body.append("</ul>");
        return wrapPage("Examples Portal", body.toString());
    }

    static String renderLoanPage(PortalStore.LoanRecord loan) {
        StringBuilder body = new StringBuilder();
        body.append("<h1>Loan Application ").append(escapeHtml(loan.id())).append("</h1>");
        body.append("<dl>");
        appendField(body, "Status", loan.status());
        appendField(body, "Type", loan.joint() ? "Joint Mortgage" : "Single Applicant Mortgage");
        appendField(body, "Amount", loan.amountSek() + " SEK");
        appendField(body, "Primary Applicant", loan.primaryCustomerId());
        if (!loan.spouseCustomerId().isBlank()) {
            appendField(body, "Spouse Co-Signer", loan.spouseCustomerId());
        }
        appendMeta(body, loan.meta());
        body.append("</dl>");
        appendTimeline(body, loan.events());
        return wrapPage("Loan " + loan.id(), body.toString());
    }

    static String renderClaimPage(PortalStore.ClaimRecord claim) {
        StringBuilder body = new StringBuilder();
        body.append("<h1>Insurance Claim ").append(escapeHtml(claim.id())).append("</h1>");
        body.append("<p><a href=\"/portal/claims/")
                .append(escapeHtml(claim.id()))
                .append("/reimbursement\">View Reimbursement Ledger</a></p>");
        body.append("<dl>");
        appendField(body, "Status", claim.status());
        appendField(body, "Claim Type", claim.claimType());
        appendField(body, "Policyholder", claim.policyholderId());
        if (!claim.spouseCustomerId().isBlank()) {
            appendField(body, "Spouse Co-Signer", claim.spouseCustomerId());
        }
        if (claim.receiptAmountSek() > 0) {
            appendField(body, "Receipt Total", claim.receiptAmountSek() + " " + claim.payoutCurrency());
        }
        appendMeta(body, claim.meta());
        body.append("</dl>");
        appendChildrenTable(body, claim.children());
        if (!claim.receiptSummary().isBlank()) {
            body.append("<h2>Receipt Summary (DocString)</h2><pre>")
                    .append(escapeHtml(claim.receiptSummary()))
                    .append("</pre>");
        }
        appendTimeline(body, claim.events());
        return wrapPage("Claim " + claim.id(), body.toString());
    }

    static String renderReimbursementPage(PortalStore.ClaimRecord claim) {
        StringBuilder body = new StringBuilder();
        body.append("<h1>Reimbursement Ledger — ")
                .append(escapeHtml(claim.id()))
                .append("</h1>");
        body.append("<p><a href=\"/portal/claims/")
                .append(escapeHtml(claim.id()))
                .append("\">Back to Claim</a></p>");
        body.append("<dl>");
        appendField(body, "Payout Status", claim.status());
        appendField(body, "Policyholder", claim.policyholderId());
        appendField(body, "Payout Amount", claim.receiptAmountSek() + " " + claim.payoutCurrency());
        appendField(
                body,
                "Spouse Co-Signed",
                claim.spouseCustomerId().isBlank() ? "No" : "Yes (" + claim.spouseCustomerId() + ")");
        appendMeta(body, claim.meta());
        body.append("</dl>");
        appendTimeline(body, claim.events());
        return wrapPage("Reimbursement " + claim.id(), body.toString());
    }

    private static void appendMeta(StringBuilder body, PortalStore.RequestMeta meta) {
        appendField(body, "Environment", meta.environment());
        appendField(body, "Execution Mode", meta.mode());
        appendField(body, "Mocked Services (X-Mock-Services)", meta.mockServices().isBlank() ? "none" : meta.mockServices());
        appendField(body, "Correlation ID (X-Correlation-Id)", meta.correlationId());
    }

    private static void appendChildrenTable(StringBuilder body, List<PortalStore.ChildBinding> children) {
        body.append("<h2>Insured Children (").append(children.size()).append(")</h2>");
        body.append("<table><thead><tr><th>Name</th><th>Age</th><th>Relation</th><th>Bound Child ID</th></tr></thead><tbody>");
        for (PortalStore.ChildBinding child : children) {
            body.append("<tr><td>")
                    .append(escapeHtml(child.name()))
                    .append("</td><td>")
                    .append(escapeHtml(child.age()))
                    .append("</td><td>")
                    .append(escapeHtml(child.relation()))
                    .append("</td><td>")
                    .append(escapeHtml(child.childId()))
                    .append("</td></tr>");
        }
        body.append("</tbody></table>");
    }

    private static void appendTimeline(StringBuilder body, List<String> events) {
        body.append("<h2>State Transitions</h2><ol>");
        for (String event : events) {
            body.append("<li>").append(escapeHtml(event)).append("</li>");
        }
        body.append("</ol>");
    }

    private static void appendField(StringBuilder body, String label, String value) {
        body.append("<dt>")
                .append(escapeHtml(label))
                .append("</dt><dd>")
                .append(escapeHtml(value))
                .append("</dd>");
    }

    private static String wrapPage(String title, String content) {
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>"
                + escapeHtml(title)
                + "</title><style>"
                + "body{font-family:system-ui,sans-serif;max-width:860px;margin:2rem auto;padding:0 1rem;line-height:1.5}"
                + "dl{display:grid;grid-template-columns:240px 1fr;gap:.4rem 1rem}"
                + "dt{font-weight:600;color:#444}dd{margin:0}"
                + "table{border-collapse:collapse;width:100%;margin:1rem 0}"
                + "th,td{border:1px solid #ddd;padding:.45rem .6rem;text-align:left}"
                + "pre{background:#f5f5f5;padding:.75rem;border-radius:4px;overflow-x:auto}"
                + "</style></head><body>"
                + content
                + "</body></html>";
    }

    static String escapeHtml(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
