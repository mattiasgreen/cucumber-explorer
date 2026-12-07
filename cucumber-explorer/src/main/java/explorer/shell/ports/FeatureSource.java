package explorer.shell.ports;

import explorer.core.catalog.FeatureText;
import java.util.List;

/**
 * Narrow driven port for loading raw {@code .feature} sources from classpath or filesystem.
 */
@FunctionalInterface
public interface FeatureSource {

    List<FeatureText> loadFeatures();
}
