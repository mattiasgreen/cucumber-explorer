package explorer.platform;

import explorer.core.catalog.FeatureText;
import explorer.shell.ports.FeatureSource;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Driven adapter implementing {@link FeatureSource} for {@code classpath:...} resources
 * and filesystem {@link Path} locations (files or directories containing {@code .feature} files).
 */
public final class ClasspathAndFileFeatureSource implements FeatureSource {

    private static final String CLASSPATH_PREFIX = "classpath:";
    private static final String FEATURE_SUFFIX = ".feature";

    private final List<String> locations;
    private final ClassLoader classLoader;

    public ClasspathAndFileFeatureSource(List<String> locations) {
        this(locations, defaultClassLoader());
    }

    public ClasspathAndFileFeatureSource(List<String> locations, ClassLoader classLoader) {
        Objects.requireNonNull(locations, "locations");
        this.locations = List.copyOf(locations);
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader");
    }

    public static ClasspathAndFileFeatureSource ofPaths(List<Path> paths) {
        Objects.requireNonNull(paths, "paths");
        List<String> pathStrings = paths.stream().map(Path::toString).toList();
        return new ClasspathAndFileFeatureSource(pathStrings);
    }

    @Override
    public List<FeatureText> loadFeatures() {
        Map<String, FeatureText> discovered = new LinkedHashMap<>();
        for (String location : locations) {
            if (location.startsWith(CLASSPATH_PREFIX)) {
                loadFromClasspath(stripLeadingSlash(location.substring(CLASSPATH_PREFIX.length())), discovered);
            } else {
                loadFromFilesystem(Path.of(location), discovered);
            }
        }
        return List.copyOf(discovered.values());
    }

    private void loadFromClasspath(String resourcePath, Map<String, FeatureText> discovered) {
        try {
            Enumeration<URL> urls = classLoader.getResources(resourcePath);
            while (urls.hasMoreElements()) {
                URL url = urls.nextElement();
                String protocol = url.getProtocol();
                if ("file".equals(protocol)) {
                    loadClasspathDirectoryOrFile(resourcePath, url, discovered);
                } else if ("jar".equals(protocol)) {
                    loadClasspathJar(resourcePath, url, discovered);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to scan classpath resource: " + resourcePath, e);
        }
    }

    private void loadClasspathDirectoryOrFile(
            String resourcePath, URL url, Map<String, FeatureText> discovered) throws IOException {
        Path root = toPath(url);
        if (Files.isRegularFile(root)) {
            if (isFeatureFile(root)) {
                String uri = CLASSPATH_PREFIX + normalizeSlashes(resourcePath);
                discovered.putIfAbsent(uri, new FeatureText(uri, Files.readString(root, StandardCharsets.UTF_8)));
            }
            return;
        }
        if (!Files.isDirectory(root)) {
            return;
        }
        String basePrefix = resourcePath.isEmpty() ? "" : normalizeSlashes(resourcePath) + "/";
        for (Path file : listSortedFeatureFiles(root)) {
            String relative = normalizeSlashes(root.relativize(file).toString());
            String uri = CLASSPATH_PREFIX + basePrefix + relative;
            discovered.putIfAbsent(uri, new FeatureText(uri, Files.readString(file, StandardCharsets.UTF_8)));
        }
    }

    private void loadClasspathJar(
            String resourcePath, URL url, Map<String, FeatureText> discovered) throws IOException {
        JarURLConnection connection = (JarURLConnection) url.openConnection();
        JarFile jarFile = connection.getJarFile();
        String normalizedBase = normalizeSlashes(resourcePath);
        String dirPrefix = normalizedBase.isEmpty() ? "" : normalizedBase + "/";

        List<JarEntry> matching = new ArrayList<>();
        Enumeration<JarEntry> entries = jarFile.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (!entry.isDirectory() && matchesJarEntry(entry.getName(), normalizedBase, dirPrefix)) {
                matching.add(entry);
            }
        }
        matching.sort(Comparator.comparing(JarEntry::getName));
        for (JarEntry entry : matching) {
            String uri = CLASSPATH_PREFIX + entry.getName();
            if (!discovered.containsKey(uri)) {
                try (InputStream stream = jarFile.getInputStream(entry)) {
                    String content = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                    discovered.put(uri, new FeatureText(uri, content));
                }
            }
        }
    }

    private void loadFromFilesystem(Path root, Map<String, FeatureText> discovered) {
        if (!Files.exists(root)) {
            return;
        }
        try {
            if (Files.isRegularFile(root)) {
                if (isFeatureFile(root)) {
                    String uri = normalizeSlashes(root.normalize().toString());
                    discovered.putIfAbsent(uri, new FeatureText(uri, Files.readString(root, StandardCharsets.UTF_8)));
                }
                return;
            }
            if (!Files.isDirectory(root)) {
                return;
            }
            for (Path file : listSortedFeatureFiles(root)) {
                String uri = normalizeSlashes(root.relativize(file).toString());
                discovered.putIfAbsent(uri, new FeatureText(uri, Files.readString(file, StandardCharsets.UTF_8)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to scan filesystem path: " + root, e);
        }
    }

    private static List<Path> listSortedFeatureFiles(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .filter(ClasspathAndFileFeatureSource::isFeatureFile)
                    .sorted(Comparator.comparing(path -> normalizeSlashes(root.relativize(path).toString())))
                    .toList();
        }
    }

    private static boolean matchesJarEntry(String name, String exactPath, String dirPrefix) {
        if (!name.endsWith(FEATURE_SUFFIX)) {
            return false;
        }
        return name.equals(exactPath) || name.startsWith(dirPrefix);
    }

    private static boolean isFeatureFile(Path path) {
        Path fileName = path.getFileName();
        return fileName != null && fileName.toString().endsWith(FEATURE_SUFFIX);
    }

    private static Path toPath(URL url) {
        try {
            return Path.of(url.toURI());
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid classpath resource URL: " + url, e);
        }
    }

    private static String stripLeadingSlash(String value) {
        String trimmed = value.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1);
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static String normalizeSlashes(String value) {
        return value.replace('\\', '/');
    }

    private static ClassLoader defaultClassLoader() {
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        return tccl != null ? tccl : ClasspathAndFileFeatureSource.class.getClassLoader();
    }
}
