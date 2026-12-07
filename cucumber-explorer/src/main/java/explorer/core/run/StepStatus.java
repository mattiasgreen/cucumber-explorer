package explorer.core.run;

/**
 * Execution status of a single step within a Run.
 */
public enum StepStatus {
    RUNNING,
    PASSED,
    FAILED,
    SKIPPED,
    PENDING,
    UNDEFINED,
    AMBIGUOUS
}
