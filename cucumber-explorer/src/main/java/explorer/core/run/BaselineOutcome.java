package explorer.core.run;

import explorer.api.Artifact;
import java.util.List;
import java.util.Objects;

/**
 * Immutable outcome of a stateless on-demand Baseline convergence callback execution.
 */
public record BaselineOutcome(
        boolean succeeded,
        List<Artifact> artifacts,
        List<RunEvent.LogLine> logs,
        String error) {

    public BaselineOutcome {
        artifacts = List.copyOf(Objects.requireNonNull(artifacts, "artifacts"));
        logs = List.copyOf(Objects.requireNonNull(logs, "logs"));
        Objects.requireNonNull(error, "error");
    }

    public String status() {
        return succeeded ? "SUCCEEDED" : "FAILED";
    }
}
