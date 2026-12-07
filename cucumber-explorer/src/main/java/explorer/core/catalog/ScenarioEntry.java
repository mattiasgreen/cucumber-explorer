package explorer.core.catalog;

import explorer.api.StepDescriptor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable indexed representation of a Gherkin {@code Scenario} or {@code Scenario Outline}
 * with unified {@code 1..N} steps (Feature Background -> Rule Background -> Scenario steps)
 * and inherited {@code effectiveTags}.
 */
public record ScenarioEntry(
        int index,
        String name,
        String description,
        String ruleName,
        List<String> effectiveTags,
        List<StepDescriptor> steps,
        List<ExampleRow> examples) {

    public ScenarioEntry {
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0");
        }
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(ruleName, "ruleName");
        effectiveTags = List.copyOf(Objects.requireNonNull(effectiveTags, "effectiveTags"));
        steps = List.copyOf(Objects.requireNonNull(steps, "steps"));
        examples = List.copyOf(Objects.requireNonNull(examples, "examples"));
    }
}
