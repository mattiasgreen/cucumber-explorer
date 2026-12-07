package explorer.api;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

final class InactiveRunContext implements RunContext {

    static final InactiveRunContext INSTANCE = new InactiveRunContext();

    private InactiveRunContext() {}

    @Override
    public boolean isActive() {
        return false;
    }

    @Override
    public boolean isTeardownEnabled() {
        return true;
    }

    @Override
    public Optional<String> stringParam(String name) {
        Objects.requireNonNull(name, "name");
        return Optional.empty();
    }

    @Override
    public String stringParam(String name, String defaultValue) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(defaultValue, "defaultValue");
        return defaultValue;
    }

    @Override
    public Optional<Boolean> booleanParam(String name) {
        Objects.requireNonNull(name, "name");
        return Optional.empty();
    }

    @Override
    public boolean booleanParam(String name, boolean defaultValue) {
        Objects.requireNonNull(name, "name");
        return defaultValue;
    }

    @Override
    public List<String> listParam(String name) {
        Objects.requireNonNull(name, "name");
        return List.of();
    }

    @Override
    public List<String> listParam(String name, List<String> defaultValue) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(defaultValue, "defaultValue");
        return List.copyOf(defaultValue);
    }

    @Override
    public Optional<Secret<String>> secretParam(String name) {
        Objects.requireNonNull(name, "name");
        return Optional.empty();
    }

    @Override
    public Map<String, String> paramsWithPrefix(String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        return Map.of();
    }

    @Override
    public void record(String label, String value) {
        // Safe CI default: no-op
    }

    @Override
    public void recordLink(String label, String url) {
        // Safe CI default: no-op
    }

    @Override
    public List<Artifact> artifacts() {
        return List.of();
    }

    @Override
    public void log(String message) {
        // Safe CI default: no-op
    }

    @Override
    public void emit(String level, String logger, String message) {
        // Safe CI default: no-op
    }
}
