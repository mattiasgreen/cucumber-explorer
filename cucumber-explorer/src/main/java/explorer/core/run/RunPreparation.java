package explorer.core.run;

import explorer.api.SliceDescriptor;
import explorer.core.catalog.BuiltSlice;
import explorer.core.catalog.Catalog;
import explorer.core.catalog.FeatureEntry;
import explorer.core.catalog.ScenarioEntry;
import explorer.core.catalog.SliceOutcome;
import explorer.core.catalog.SliceRejection;
import explorer.core.catalog.SliceSynthesizer;
import explorer.core.param.ParameterEngine;
import explorer.core.param.ValidationOutcome;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure Functional Core upfront validation pipeline: resolves the target Scenario from the
 * {@link Catalog}, synthesizes the {@code 1..N} {@link BuiltSlice}, and validates Run Parameters.
 */
public sealed interface RunPreparation permits RunPreparation.Ready, RunPreparation.Rejected {

    record Ready(BuiltSlice slice, Map<String, Object> resolvedParams) implements RunPreparation {
        public Ready {
            Objects.requireNonNull(slice, "slice");
            Objects.requireNonNull(resolvedParams, "resolvedParams");
            resolvedParams = Collections.unmodifiableMap(new LinkedHashMap<>(resolvedParams));
        }
    }

    record Rejected(RunRejection rejection) implements RunPreparation {
        public Rejected {
            Objects.requireNonNull(rejection, "rejection");
        }
    }

    static RunPreparation prepare(Catalog catalog, RunRequest request, RuntimeConfig config) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(config, "config");

        Optional<FeatureEntry> featureOpt = findFeature(catalog, request.featureUri());
        if (featureOpt.isEmpty()) {
            return new Rejected(new RunRejection.ScenarioNotFound(request.featureUri(), request.scenarioIndex()));
        }
        FeatureEntry feature = featureOpt.get();
        if (request.scenarioIndex() >= feature.scenarios().size()) {
            return new Rejected(new RunRejection.ScenarioNotFound(request.featureUri(), request.scenarioIndex()));
        }
        ScenarioEntry scenario = feature.scenarios().get(request.scenarioIndex());
        SliceOutcome sliceOutcome =
                SliceSynthesizer.synthesize(feature, scenario, request.stopAtStep(), request.overrides());
        if (sliceOutcome instanceof SliceRejection rej) {
            return new Rejected(new RunRejection.InvalidSlice(rej.reason()));
        }
        BuiltSlice built = (BuiltSlice) sliceOutcome;
        ValidationOutcome validation = ParameterEngine.validateAndResolve(
                built.descriptor(), config.resolvers(), config.validators(), request.submittedParameters());
        if (validation instanceof ValidationOutcome.Invalid invalid) {
            return new Rejected(new RunRejection.InvalidParameters(invalid.fieldErrors()));
        }
        ValidationOutcome.Valid valid = (ValidationOutcome.Valid) validation;
        return new Ready(built, valid.resolvedRunValues());
    }

    static Map<String, Object> prepareTeardownParameters(
            Catalog catalog, RuntimeConfig config, Map<String, Object> submittedValues) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(submittedValues, "submittedValues");

        List<SliceDescriptor> probes = new ArrayList<>();
        probes.add(new SliceDescriptor("", "", "", List.of(), List.of()));
        for (FeatureEntry feature : catalog.features()) {
            for (ScenarioEntry scenario : feature.scenarios()) {
                probes.add(new SliceDescriptor(
                        feature.uri(),
                        feature.name(),
                        scenario.name(),
                        scenario.effectiveTags(),
                        scenario.steps()));
            }
        }
        return ParameterEngine.prepareTeardownParameters(probes, config.resolvers(), submittedValues);
    }

    private static Optional<FeatureEntry> findFeature(Catalog catalog, String featureUri) {
        for (FeatureEntry entry : catalog.features()) {
            if (entry.uri().equals(featureUri)) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }
}
