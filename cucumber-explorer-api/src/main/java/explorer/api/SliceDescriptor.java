package explorer.api;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Immutable descriptor of the currently selected Slice passed to {@link ParameterResolver}
 * and {@link ParameterValidator}.
 */
public record SliceDescriptor(
        String featureUri,
        String featureName,
        String scenarioName,
        List<String> effectiveTags,
        List<StepDescriptor> activeSteps) {

    public SliceDescriptor {
        Objects.requireNonNull(featureUri, "featureUri");
        Objects.requireNonNull(featureName, "featureName");
        Objects.requireNonNull(scenarioName, "scenarioName");
        effectiveTags = List.copyOf(Objects.requireNonNull(effectiveTags, "effectiveTags"));
        activeSteps = List.copyOf(Objects.requireNonNull(activeSteps, "activeSteps"));
    }

    public boolean hasAnyTag(String... tags) {
        Objects.requireNonNull(tags, "tags");
        if (tags.length == 0 || effectiveTags.isEmpty()) {
            return false;
        }
        Set<String> normalizedEffective =
                effectiveTags.stream().map(SliceDescriptor::normalizeTag).collect(Collectors.toSet());
        for (String tag : tags) {
            if (tag != null && normalizedEffective.contains(normalizeTag(tag))) {
                return true;
            }
        }
        return false;
    }

    public List<StepDescriptor> stepsMatching(String regex) {
        Objects.requireNonNull(regex, "regex");
        return stepsMatching(Pattern.compile(regex));
    }

    public List<StepDescriptor> stepsMatching(Pattern pattern) {
        Objects.requireNonNull(pattern, "pattern");
        return activeSteps.stream()
                .filter(step -> pattern.matcher(step.text()).find())
                .toList();
    }

    public boolean hasStepMatching(String regex) {
        Objects.requireNonNull(regex, "regex");
        return hasStepMatching(Pattern.compile(regex));
    }

    public boolean hasStepMatching(Pattern pattern) {
        Objects.requireNonNull(pattern, "pattern");
        return activeSteps.stream().anyMatch(step -> pattern.matcher(step.text()).find());
    }

    private static String normalizeTag(String tag) {
        String trimmed = tag.trim();
        return trimmed.startsWith("@") ? trimmed : "@" + trimmed;
    }
}
