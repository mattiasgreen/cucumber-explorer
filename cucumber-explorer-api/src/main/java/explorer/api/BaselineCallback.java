package explorer.api;

/**
 * Optional consumer-provided stateless, idempotent callback invoked on demand via
 * {@code POST /api/baseline} or before a Run ({@code resetToBaselineBeforeRun=true}) to converge
 * selected identities to a declared starting Baseline state.
 */
@FunctionalInterface
public interface BaselineCallback {
    void resetToBaseline(RunContext context);
}
