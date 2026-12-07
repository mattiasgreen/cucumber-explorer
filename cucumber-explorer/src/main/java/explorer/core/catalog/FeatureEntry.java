package explorer.core.catalog;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable indexed representation of a single Gherkin {@code Feature}.
 */
public record FeatureEntry(
        String uri, String name, String description, List<String> tags, List<ScenarioEntry> scenarios) {

    public FeatureEntry {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        tags = List.copyOf(Objects.requireNonNull(tags, "tags"));
        scenarios = List.copyOf(Objects.requireNonNull(scenarios, "scenarios"));
    }

    public Optional<ScenarioEntry> findScenario(int index) {
        return scenarios.stream().filter(s -> s.index() == index).findFirst();
    }
}
