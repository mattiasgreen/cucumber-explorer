package explorer.core.common;

import java.util.Objects;

/**
 * Immutable build and source provenance metadata generated at build time.
 */
public record BuildProvenance(String version, String gitSha, String buildTime) {

    public BuildProvenance {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(gitSha, "gitSha");
        Objects.requireNonNull(buildTime, "buildTime");
        if (version.isBlank()) {
            throw new IllegalArgumentException("version must not be blank");
        }
        if (gitSha.isBlank()) {
            throw new IllegalArgumentException("gitSha must not be blank");
        }
        if (buildTime.isBlank()) {
            throw new IllegalArgumentException("buildTime must not be blank");
        }
    }
}
