package explorer.web;

import explorer.core.wire.StaticAssetPath;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * Classpath static asset loader under {@code /explorer/web/} with strict path-traversal protection.
 */
public final class StaticAssets {

    private static final String BASE_PREFIX = "explorer/web/";

    private final ClassLoader classLoader;

    public StaticAssets() {
        this(StaticAssets.class.getClassLoader());
    }

    public StaticAssets(ClassLoader classLoader) {
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader");
    }

    public sealed interface AssetOutcome
            permits AssetOutcome.Found, AssetOutcome.NotFound, AssetOutcome.Forbidden {

        final class Found implements AssetOutcome {
            private final byte[] bytes;
            private final String contentType;

            public Found(byte[] bytes, String contentType) {
                this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
                this.contentType = Objects.requireNonNull(contentType, "contentType");
            }

            public byte[] bytes() {
                return bytes.clone();
            }

            public String contentType() {
                return contentType;
            }
        }

        record NotFound(String path) implements AssetOutcome {}

        record Forbidden(String reason) implements AssetOutcome {}
    }

    public AssetOutcome load(String rawPath) {
        StaticAssetPath pathOutcome = StaticAssetPath.resolve(rawPath);
        if (pathOutcome instanceof StaticAssetPath.Forbidden forbidden) {
            return new AssetOutcome.Forbidden(forbidden.reason());
        }
        StaticAssetPath.Resolved resolved = (StaticAssetPath.Resolved) pathOutcome;
        String resource = BASE_PREFIX + resolved.resourcePath();
        try (InputStream in = classLoader.getResourceAsStream(resource)) {
            if (in == null) {
                return new AssetOutcome.NotFound(rawPath);
            }
            return new AssetOutcome.Found(in.readAllBytes(), resolved.contentType());
        } catch (IOException ex) {
            return new AssetOutcome.NotFound(rawPath);
        }
    }
}
