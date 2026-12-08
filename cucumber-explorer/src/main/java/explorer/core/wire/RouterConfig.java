package explorer.core.wire;

import explorer.core.run.RuntimeConfig;
import java.util.Objects;

/**
 * Immutable configuration bundle passed into {@code ApiRouter}.
 */
public record RouterConfig(
        RuntimeConfig runtimeConfig,
        ProfileCatalog profileCatalog,
        RuntimeInfo runtimeInfo,
        HttpSecurityPolicy securityPolicy) {

    public RouterConfig {
        Objects.requireNonNull(runtimeConfig, "runtimeConfig");
        Objects.requireNonNull(profileCatalog, "profileCatalog");
        Objects.requireNonNull(runtimeInfo, "runtimeInfo");
        Objects.requireNonNull(securityPolicy, "securityPolicy");
    }

    public boolean teardownSupported() {
        return runtimeConfig.teardownSupported();
    }
}
