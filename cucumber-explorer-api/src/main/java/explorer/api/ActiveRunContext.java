package explorer.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

final class ActiveRunContext implements RunContext {

    private static final String DEFAULT_LOG_LEVEL = "INFO";
    private static final String DEFAULT_LOGGER = "explorer";

    private final boolean teardownEnabled;
    private final Map<String, Object> parameters;
    private final ExplorerLogBridge.EventSink logSink;
    private final List<Artifact> artifacts = new ArrayList<>();

    ActiveRunContext(boolean teardownEnabled, Map<String, Object> parameters, ExplorerLogBridge.EventSink logSink) {
        Objects.requireNonNull(parameters, "parameters");
        Objects.requireNonNull(logSink, "logSink");
        this.teardownEnabled = teardownEnabled;
        this.parameters = copyParameters(parameters);
        this.logSink = logSink;
    }

    private static Map<String, Object> copyParameters(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "parameter key");
            Object value = Objects.requireNonNull(entry.getValue(), "parameter value for " + key);
            copy.put(key, copyValue(value));
        }
        return Collections.unmodifiableMap(copy);
    }

    private static Object copyValue(Object value) {
        if (value instanceof List<?> list) {
            List<String> strings = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item instanceof Secret<?>) {
                    throw new IllegalArgumentException("List parameters must not contain Secret values");
                }
                strings.add(Objects.requireNonNull(item, "list element").toString());
            }
            return List.copyOf(strings);
        }
        return value;
    }

    @Override
    public boolean isActive() {
        return true;
    }

    @Override
    public boolean isTeardownEnabled() {
        return teardownEnabled;
    }

    @Override
    public Optional<String> stringParam(String name) {
        Objects.requireNonNull(name, "name");
        Object value = parameters.get(name);
        if (value instanceof String str) {
            return Optional.of(str);
        }
        return Optional.empty();
    }

    @Override
    public String stringParam(String name, String defaultValue) {
        Objects.requireNonNull(defaultValue, "defaultValue");
        return stringParam(name).orElse(defaultValue);
    }

    @Override
    public Optional<Boolean> booleanParam(String name) {
        Objects.requireNonNull(name, "name");
        Object value = parameters.get(name);
        if (value instanceof Boolean bool) {
            return Optional.of(bool);
        }
        if (value instanceof String str) {
            if ("true".equalsIgnoreCase(str)) {
                return Optional.of(Boolean.TRUE);
            }
            if ("false".equalsIgnoreCase(str)) {
                return Optional.of(Boolean.FALSE);
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean booleanParam(String name, boolean defaultValue) {
        return booleanParam(name).orElse(defaultValue);
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<String> listParam(String name) {
        Objects.requireNonNull(name, "name");
        Object value = parameters.get(name);
        if (value instanceof List<?> list) {
            return (List<String>) list;
        }
        return List.of();
    }

    @Override
    public List<String> listParam(String name, List<String> defaultValue) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(defaultValue, "defaultValue");
        Object value = parameters.get(name);
        if (value instanceof List<?>) {
            return listParam(name);
        }
        return List.copyOf(defaultValue);
    }

    @Override
    public Optional<Secret<String>> secretParam(String name) {
        Objects.requireNonNull(name, "name");
        Object value = parameters.get(name);
        if (value instanceof Secret<?> secret && secret.reveal() instanceof String str) {
            return Optional.of(new Secret<>(str));
        }
        return Optional.empty();
    }

    @Override
    public Map<String, String> paramsWithPrefix(String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        Map<String, String> matched = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith(prefix)) {
                continue;
            }
            Object value = entry.getValue();
            if (value instanceof Secret<?>) {
                continue;
            }
            String stripped = key.substring(prefix.length());
            if (value instanceof String str) {
                matched.put(stripped, str);
            } else if (value instanceof Boolean bool) {
                matched.put(stripped, bool.toString());
            }
        }
        return Collections.unmodifiableMap(matched);
    }

    @Override
    public void record(String label, String value) {
        Artifact.Value artifact = new Artifact.Value(label, value);
        synchronized (artifacts) {
            artifacts.add(artifact);
        }
    }

    @Override
    public void recordLink(String label, String url) {
        Artifact.Link artifact = new Artifact.Link(label, url);
        synchronized (artifacts) {
            artifacts.add(artifact);
        }
    }

    @Override
    public List<Artifact> artifacts() {
        synchronized (artifacts) {
            return List.copyOf(artifacts);
        }
    }

    @Override
    public void log(String message) {
        Objects.requireNonNull(message, "message");
        logSink.accept(DEFAULT_LOG_LEVEL, DEFAULT_LOGGER, ExplorerLogBridge.sanitize(message));
    }

    @Override
    public void emit(String level, String logger, String message) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(logger, "logger");
        Objects.requireNonNull(message, "message");
        logSink.accept(
                ExplorerLogBridge.sanitize(level),
                ExplorerLogBridge.sanitize(logger),
                ExplorerLogBridge.sanitize(message));
    }
}
