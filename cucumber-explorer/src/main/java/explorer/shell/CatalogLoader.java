package explorer.shell;

import explorer.core.catalog.Catalog;
import explorer.core.catalog.CatalogIndexer;
import explorer.shell.ports.FeatureSource;
import java.util.Objects;

/**
 * Humble shell coordinator that reads raw {@code .feature} texts from {@link FeatureSource}
 * and delegates indexing to the pure {@link CatalogIndexer}.
 */
public final class CatalogLoader {

    private final FeatureSource featureSource;

    public CatalogLoader(FeatureSource featureSource) {
        this.featureSource = Objects.requireNonNull(featureSource, "featureSource");
    }

    public Catalog loadCatalog() {
        return CatalogIndexer.index(featureSource.loadFeatures());
    }
}
