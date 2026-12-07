package explorer.core.run;

import explorer.api.Artifact;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Algebraic sum type modeling a Run's complete lifecycle statechart:
 * {@code Idle | Running | Succeeded | Failed | Cancelled}.
 */
public sealed interface RunState
        permits RunState.Idle, RunState.Running, RunState.Succeeded, RunState.Failed, RunState.Cancelled {

    record Idle() implements RunState {
        public static final Idle INSTANCE = new Idle();
    }

    record Running(String runId, Instant startedAt, List<StepRecord> steps, List<RunEvent.LogLine> logs)
            implements RunState {

        public Running {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(startedAt, "startedAt");
            steps = List.copyOf(steps);
            logs = List.copyOf(logs);
        }
    }

    record Succeeded(
            String runId,
            Instant startedAt,
            Instant finishedAt,
            List<StepRecord> steps,
            List<RunEvent.LogLine> logs,
            List<Artifact> artifacts)
            implements RunState {

        public Succeeded {
            validateHeader(runId, startedAt, finishedAt);
            steps = List.copyOf(steps);
            logs = List.copyOf(logs);
            artifacts = List.copyOf(artifacts);
        }
    }

    record Failed(
            String runId,
            Instant startedAt,
            Instant finishedAt,
            List<StepRecord> steps,
            List<RunEvent.LogLine> logs,
            List<Artifact> artifacts,
            String errorMessage)
            implements RunState {

        public Failed {
            validateHeader(runId, startedAt, finishedAt);
            steps = List.copyOf(steps);
            logs = List.copyOf(logs);
            artifacts = List.copyOf(artifacts);
            Objects.requireNonNull(errorMessage, "errorMessage");
        }
    }

    record Cancelled(
            String runId,
            Instant startedAt,
            Instant finishedAt,
            List<StepRecord> steps,
            List<RunEvent.LogLine> logs,
            List<Artifact> artifacts,
            String reason)
            implements RunState {

        public Cancelled {
            validateHeader(runId, startedAt, finishedAt);
            steps = List.copyOf(steps);
            logs = List.copyOf(logs);
            artifacts = List.copyOf(artifacts);
            Objects.requireNonNull(reason, "reason");
        }
    }

    private static void validateHeader(String runId, Instant startedAt, Instant finishedAt) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(startedAt, "startedAt");
        Objects.requireNonNull(finishedAt, "finishedAt");
    }
}
