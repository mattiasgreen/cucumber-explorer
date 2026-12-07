package explorer.core.run;

import java.util.Objects;

/**
 * Outcome of submitting a {@link RunRequest} to {@code ExplorerRuntime}.
 */
public sealed interface RunSubmission permits RunSubmission.Accepted, RunSubmission.Rejected {

    record Accepted(String runId, String traceparent) implements RunSubmission {
        public Accepted {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(traceparent, "traceparent");
        }
    }

    record Rejected(RunRejection rejection) implements RunSubmission {
        public Rejected {
            Objects.requireNonNull(rejection, "rejection");
        }
    }
}
