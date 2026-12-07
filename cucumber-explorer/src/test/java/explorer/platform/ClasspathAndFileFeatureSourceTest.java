package explorer.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.core.catalog.Catalog;
import explorer.core.catalog.FeatureText;
import explorer.shell.CatalogLoader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClasspathAndFileFeatureSourceTest {

    @Test
    void loadsFromClasspathDirectoryAndSingleFileViaCatalogLoader() {
        ClasspathAndFileFeatureSource dirSource =
                new ClasspathAndFileFeatureSource(List.of("classpath:catalog-fixtures"));
        Catalog catalog = new CatalogLoader(dirSource).loadCatalog();

        assertTrue(catalog.parseErrors().isEmpty());
        assertEquals(1, catalog.features().size());
        assertEquals("classpath:catalog-fixtures/sample.feature", catalog.features().get(0).uri());
        assertEquals("Classpath Fixture Feature", catalog.features().get(0).name());

        ClasspathAndFileFeatureSource fileSource =
                new ClasspathAndFileFeatureSource(List.of("classpath:/catalog-fixtures/sample.feature"));
        List<FeatureText> single = fileSource.loadFeatures();
        assertEquals(1, single.size());
        assertEquals("classpath:catalog-fixtures/sample.feature", single.get(0).uri());
    }

    @Test
    void loadsFromFilesystemDirectoryAndSingleFileSortedDeterministically(@TempDir Path tempDir) throws IOException {
        Path nested = tempDir.resolve("sub");
        Files.createDirectories(nested);
        Files.writeString(
                tempDir.resolve("b.feature"),
                "Feature: B\n  Scenario: S2\n    Given b\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                nested.resolve("a.feature"),
                "Feature: A\n  Scenario: S1\n    Given a\n",
                StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("README.txt"), "ignored", StandardCharsets.UTF_8);

        ClasspathAndFileFeatureSource dirSource = ClasspathAndFileFeatureSource.ofPaths(List.of(tempDir));
        List<FeatureText> loaded = dirSource.loadFeatures();

        assertEquals(2, loaded.size());
        assertEquals("b.feature", loaded.get(0).uri());
        assertEquals("sub/a.feature", loaded.get(1).uri());

        ClasspathAndFileFeatureSource singleFileSource =
                ClasspathAndFileFeatureSource.ofPaths(List.of(nested.resolve("a.feature")));
        assertEquals(1, singleFileSource.loadFeatures().size());

        ClasspathAndFileFeatureSource missingSource =
                ClasspathAndFileFeatureSource.ofPaths(List.of(tempDir.resolve("does-not-exist")));
        assertTrue(missingSource.loadFeatures().isEmpty());
    }
}
