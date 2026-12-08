package explorer.api;

/**
 * Optional consumer-provided stateless callback invoked on demand via {@code POST /api/teardown}
 * to dispose lingering test state for the active {@link RunParameter} values.
 */
@FunctionalInterface
public interface TeardownCallback {
    void teardown(RunContext context);
}
