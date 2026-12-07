package explorer.core.run;

import java.util.Map;
import java.util.Objects;

/**
 * Typed rejection reasons returned when a Run cannot be accepted.
 */
public sealed interface RunRejection
        permits RunRejection.Saturated,
                RunRejection.InvalidSlice,
                RunRejection.InvalidParameters,
                RunRejection.ScenarioNotFound {

    record Saturated(int activeRuns, int maxConcurrentRuns) implements RunRejection {
        public Saturated {
            if (activeRuns < 0 || maxConcurrentRuns < 1) {
                throw new IllegalArgumentException("Invalid saturation counts");
            }
        }
    }

    record InvalidSlice(String reason) implements RunRejection {
        public InvalidSlice {
            Objects.requireNonNull(reason, "reason");
        }
    }

    record InvalidParameters(Map<String, String> fieldErrors) implements RunRejection {
        public InvalidParameters {
            fieldErrors = Map.copyOf(Objects.requireNonNull(fieldErrors, "fieldErrors"));
        }
    }

    record ScenarioNotFound(String featureUri, int scenarioIndex) implements RunRejection {
        public ScenarioNotFound {
            Objects.requireNonNull(featureUri, "featureUri");
        }
    }
}
