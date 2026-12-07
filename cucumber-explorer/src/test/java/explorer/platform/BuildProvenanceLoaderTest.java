package explorer.platform;

import static org.junit.jupiter.api.Assertions.assertFalse;

import explorer.core.common.BuildProvenance;
import org.junit.jupiter.api.Test;

class BuildProvenanceLoaderTest {

    @Test
    void loadsGeneratedProvenanceProperties() {
        BuildProvenance provenance = BuildProvenanceLoader.load();
        assertFalse(provenance.version().isBlank());
        assertFalse(provenance.gitSha().isBlank());
        assertFalse(provenance.buildTime().isBlank());
    }
}
