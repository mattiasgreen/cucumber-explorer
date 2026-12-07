package explorer.core.wire;

import explorer.core.common.BuildProvenance;
import java.util.Objects;

/**
 * Immutable build and host runtime provenance metadata served by {@code /api/version} and {@code /api/diagnostics}.
 */
public record RuntimeInfo(BuildProvenance provenance, String javaVersion, String osName) {

    public RuntimeInfo {
        Objects.requireNonNull(provenance, "provenance");
        Objects.requireNonNull(javaVersion, "javaVersion");
        Objects.requireNonNull(osName, "osName");
    }
}
