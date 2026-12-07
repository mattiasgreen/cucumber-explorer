package explorer.core.wire;

import explorer.api.Profile;
import java.util.List;
import java.util.Objects;

/**
 * Immutable holder for consumer-configured {@link Profile}s.
 */
public record ProfileCatalog(List<Profile> profiles) {

    public static final ProfileCatalog EMPTY = new ProfileCatalog(List.of());

    public ProfileCatalog {
        profiles = List.copyOf(Objects.requireNonNull(profiles, "profiles"));
    }
}
