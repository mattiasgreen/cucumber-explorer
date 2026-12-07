package explorer.platform;

import explorer.core.common.BuildProvenance;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Loads build/git provenance metadata generated into {@code explorer-provenance.properties}.
 */
public final class BuildProvenanceLoader {

    private static final String RESOURCE_PATH = "/explorer-provenance.properties";

    private BuildProvenanceLoader() {}

    public static BuildProvenance load() {
        Properties props = new Properties();
        try (InputStream stream = BuildProvenanceLoader.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream != null) {
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    props.load(reader);
                }
            }
        } catch (IOException ignored) {
            return new BuildProvenance("dev", "dev", "unknown");
        }
        return new BuildProvenance(
                nonBlankOrDefault(props.getProperty("version"), "dev"),
                nonBlankOrDefault(props.getProperty("gitSha"), "dev"),
                nonBlankOrDefault(props.getProperty("buildTime"), "unknown"));
    }

    private static String nonBlankOrDefault(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }
}
