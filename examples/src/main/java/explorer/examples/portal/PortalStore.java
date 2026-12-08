package explorer.examples.portal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Thread-safe in-memory state store for the self-contained examples API and HTML portal.
 */
public final class PortalStore {

    private final AtomicInteger loanSeq = new AtomicInteger(1000);
    private final AtomicInteger claimSeq = new AtomicInteger(2000);
    private final Map<String, LoanRecord> loans = new ConcurrentHashMap<>();
    private final Map<String, ClaimRecord> claims = new ConcurrentHashMap<>();

    public record RequestMeta(String environment, String mode, String mockServices, String correlationId) {}

    public record ChildBinding(String name, String age, String relation, String childId) {}

    public record LoanRecord(
            String id,
            String status,
            int amountSek,
            boolean joint,
            String primaryCustomerId,
            String spouseCustomerId,
            RequestMeta meta,
            List<String> events,
            boolean tornDown) {

        public LoanRecord {
            events = List.copyOf(events);
        }

        @Override
        public List<String> events() {
            return List.copyOf(events);
        }

        LoanRecord withTransition(
                String nextStatus, String nextSpouseId, String eventDescription, RequestMeta latestMeta) {
            List<String> updated = new ArrayList<>(events);
            updated.add(eventDescription);
            return new LoanRecord(
                    id,
                    nextStatus,
                    amountSek,
                    joint,
                    primaryCustomerId,
                    nextSpouseId,
                    latestMeta,
                    List.copyOf(updated),
                    tornDown);
        }

        LoanRecord markTornDown(RequestMeta latestMeta) {
            List<String> updated = new ArrayList<>(events);
            updated.add("Torn down via DELETE /api/teardown/" + id);
            return new LoanRecord(
                    id,
                    "TORN_DOWN",
                    amountSek,
                    joint,
                    primaryCustomerId,
                    spouseCustomerId,
                    latestMeta,
                    List.copyOf(updated),
                    true);
        }
    }

    public record ClaimRecord(
            String id,
            String claimType,
            String status,
            String policyholderId,
            String spouseCustomerId,
            List<ChildBinding> children,
            int receiptAmountSek,
            String receiptSummary,
            String payoutCurrency,
            RequestMeta meta,
            List<String> events,
            boolean tornDown) {

        public ClaimRecord {
            children = List.copyOf(children);
            events = List.copyOf(events);
        }

        @Override
        public List<ChildBinding> children() {
            return List.copyOf(children);
        }

        @Override
        public List<String> events() {
            return List.copyOf(events);
        }

        ClaimRecord withEvent(String nextStatus, String eventDescription, RequestMeta latestMeta) {
            List<String> updated = new ArrayList<>(events);
            updated.add(eventDescription);
            return new ClaimRecord(
                    id,
                    claimType,
                    nextStatus,
                    policyholderId,
                    spouseCustomerId,
                    children,
                    receiptAmountSek,
                    receiptSummary,
                    payoutCurrency,
                    latestMeta,
                    List.copyOf(updated),
                    tornDown);
        }

        ClaimRecord withReceipts(int amountSek, String summary, RequestMeta latestMeta) {
            List<String> updated = new ArrayList<>(events);
            updated.add("Uploaded receipts totaling " + amountSek + " SEK");
            return new ClaimRecord(
                    id,
                    claimType,
                    "RECEIPTS_UPLOADED",
                    policyholderId,
                    spouseCustomerId,
                    children,
                    amountSek,
                    summary,
                    payoutCurrency,
                    latestMeta,
                    List.copyOf(updated),
                    tornDown);
        }

        ClaimRecord withSpouseCoSign(String spouseId, RequestMeta latestMeta) {
            List<String> updated = new ArrayList<>(events);
            updated.add("Spouse " + spouseId + " co-signed reimbursement declaration");
            return new ClaimRecord(
                    id,
                    claimType,
                    "SPOUSE_COSIGNED",
                    policyholderId,
                    spouseId,
                    children,
                    receiptAmountSek,
                    receiptSummary,
                    payoutCurrency,
                    latestMeta,
                    List.copyOf(updated),
                    tornDown);
        }

        ClaimRecord withPayoutApproved(String currency, RequestMeta latestMeta) {
            String resolvedCurrency = currency.isBlank() ? payoutCurrency : currency;
            List<String> updated = new ArrayList<>(events);
            updated.add("Approved reimbursement payout of " + receiptAmountSek + " " + resolvedCurrency);
            return new ClaimRecord(
                    id,
                    claimType,
                    "PAYOUT_COMPLETED",
                    policyholderId,
                    spouseCustomerId,
                    children,
                    receiptAmountSek,
                    receiptSummary,
                    resolvedCurrency,
                    latestMeta,
                    List.copyOf(updated),
                    tornDown);
        }

        ClaimRecord markTornDown(RequestMeta latestMeta) {
            List<String> updated = new ArrayList<>(events);
            updated.add("Torn down via DELETE /api/teardown/" + id);
            return new ClaimRecord(
                    id,
                    claimType,
                    "TORN_DOWN",
                    policyholderId,
                    spouseCustomerId,
                    children,
                    receiptAmountSek,
                    receiptSummary,
                    payoutCurrency,
                    latestMeta,
                    List.copyOf(updated),
                    true);
        }
    }

    public String formatGreeting(String name, String lang) {
        String safeName = name.isBlank() ? "World" : name;
        if ("sv".equalsIgnoreCase(lang)) {
            return "Hej, " + safeName;
        }
        return "Hello, " + safeName;
    }

    public LoanRecord createLoan(int amountSek, boolean joint, String primaryCustomerId, RequestMeta meta) {
        String id = "LOAN-" + loanSeq.incrementAndGet();
        String kind = joint ? "joint" : "single";
        LoanRecord record = new LoanRecord(
                id,
                "SUBMITTED",
                amountSek,
                joint,
                primaryCustomerId,
                "",
                meta,
                List.of("Submitted " + kind + " loan for " + amountSek + " SEK by " + primaryCustomerId),
                false);
        loans.put(id, record);
        return record;
    }

    public Optional<LoanRecord> updateLoan(
            String id, String nextStatus, String spouseCustomerId, String eventDescription, RequestMeta meta) {
        LoanRecord updated = loans.computeIfPresent(id, (key, existing) -> {
            String resolvedSpouse = spouseCustomerId.isBlank() ? existing.spouseCustomerId() : spouseCustomerId;
            return existing.withTransition(nextStatus, resolvedSpouse, eventDescription, meta);
        });
        return Optional.ofNullable(updated);
    }

    public Optional<LoanRecord> findLoan(String id) {
        return Optional.ofNullable(loans.get(id));
    }

    public List<LoanRecord> listLoans() {
        return loans.values().stream()
                .sorted(Comparator.comparing(LoanRecord::id).reversed())
                .toList();
    }

    public ClaimRecord createClaim(
            String claimType, String policyholderId, List<ChildBinding> children, RequestMeta meta) {
        String id = "CLM-" + claimSeq.incrementAndGet();
        ClaimRecord record = new ClaimRecord(
                id,
                claimType,
                "FILED",
                policyholderId,
                "",
                List.copyOf(children),
                0,
                "",
                "SEK",
                meta,
                List.of("Filed " + claimType + " claim for policyholder " + policyholderId + " (" + children.size()
                        + " children)"),
                false);
        claims.put(id, record);
        return record;
    }

    public Optional<ClaimRecord> requestReceipts(String id, RequestMeta meta) {
        return Optional.ofNullable(claims.computeIfPresent(
                id, (key, existing) -> existing.withEvent("RECEIPTS_REQUESTED", "Support requested receipts", meta)));
    }

    public Optional<ClaimRecord> uploadReceipts(String id, int amountSek, String summary, RequestMeta meta) {
        return Optional.ofNullable(
                claims.computeIfPresent(id, (key, existing) -> existing.withReceipts(amountSek, summary, meta)));
    }

    public Optional<ClaimRecord> coSignClaim(String id, String spouseId, RequestMeta meta) {
        return Optional.ofNullable(
                claims.computeIfPresent(id, (key, existing) -> existing.withSpouseCoSign(spouseId, meta)));
    }

    public Optional<ClaimRecord> approveClaimPayout(String id, String currency, RequestMeta meta) {
        return Optional.ofNullable(
                claims.computeIfPresent(id, (key, existing) -> existing.withPayoutApproved(currency, meta)));
    }

    public Optional<ClaimRecord> findClaim(String id) {
        return Optional.ofNullable(claims.get(id));
    }

    public List<ClaimRecord> listClaims() {
        return claims.values().stream()
                .sorted(Comparator.comparing(ClaimRecord::id).reversed())
                .toList();
    }

    public boolean teardown(String id, RequestMeta meta) {
        LoanRecord loan = loans.computeIfPresent(id, (key, existing) -> existing.markTornDown(meta));
        if (loan != null) {
            return true;
        }
        ClaimRecord claim = claims.computeIfPresent(id, (key, existing) -> existing.markTornDown(meta));
        return claim != null;
    }

    public record TeardownCounts(int removedLoans, int removedClaims) {}

    public TeardownCounts teardownByIdentities(Set<String> identities) {
        Set<String> normalized = identities.stream()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        if (normalized.isEmpty()) {
            return new TeardownCounts(0, 0);
        }
        int removedLoans = 0;
        for (LoanRecord loan : List.copyOf(loans.values())) {
            boolean matches = normalized.contains(loan.primaryCustomerId())
                    || normalized.contains(loan.spouseCustomerId());
            if (matches && loans.remove(loan.id(), loan)) {
                removedLoans++;
            }
        }
        int removedClaims = 0;
        for (ClaimRecord claim : List.copyOf(claims.values())) {
            boolean childMatch = claim.children().stream()
                    .anyMatch(child -> normalized.contains(child.childId()));
            boolean matches = normalized.contains(claim.policyholderId())
                    || normalized.contains(claim.spouseCustomerId())
                    || childMatch;
            if (matches && claims.remove(claim.id(), claim)) {
                removedClaims++;
            }
        }
        return new TeardownCounts(removedLoans, removedClaims);
    }
}
