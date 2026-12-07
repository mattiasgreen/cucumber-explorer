package explorer.core.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import explorer.api.Secret;
import org.junit.jupiter.api.Test;

class CoreCommonTest {

    @Test
    void secretRedactsToStringAndRevealsInnerValue() {
        Secret<String> secret = new Secret<>("top-secret-token");
        assertEquals("[REDACTED]", secret.toString());
        assertEquals("top-secret-token", secret.reveal());
    }

    @Test
    void secretRejectsNull() {
        assertThrows(NullPointerException.class, () -> new Secret<>(null));
    }

    @Test
    void buildProvenanceValidatesNonBlankFields() {
        BuildProvenance provenance = new BuildProvenance("0.1.0", "abc1234", "2026-12-06T00:00:00Z");
        assertEquals("0.1.0", provenance.version());
        assertEquals("abc1234", provenance.gitSha());
        assertEquals("2026-12-06T00:00:00Z", provenance.buildTime());

        assertThrows(IllegalArgumentException.class, () -> new BuildProvenance(" ", "abc", "2026-12-06T00:00:00Z"));
        assertThrows(IllegalArgumentException.class, () -> new BuildProvenance("0.1.0", " ", "2026-12-06T00:00:00Z"));
        assertThrows(IllegalArgumentException.class, () -> new BuildProvenance("0.1.0", "abc", " "));
    }
}
