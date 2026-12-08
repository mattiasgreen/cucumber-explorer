package explorer.core.wire;

import explorer.api.Artifact;
import explorer.api.ParameterResolver;
import explorer.api.ParameterValidator;
import explorer.api.Profile;
import explorer.api.StepDescriptor;
import explorer.core.catalog.BuiltSlice;
import explorer.core.catalog.Catalog;
import explorer.core.catalog.CatalogParseError;
import explorer.core.catalog.ExampleRow;
import explorer.core.catalog.FeatureEntry;
import explorer.core.catalog.ScenarioEntry;
import explorer.core.catalog.SliceOutcome;
import explorer.core.catalog.SliceRejection;
import explorer.core.catalog.SliceSynthesizer;
import explorer.core.common.BuildProvenance;
import explorer.core.diagnostics.DiagnosticSnapshot;
import explorer.core.diagnostics.FlightEntry;
import explorer.core.json.JsonCodec;
import explorer.core.json.JsonValue;
import explorer.core.json.JsonValue.JsonArray;
import explorer.core.json.JsonValue.JsonBoolean;
import explorer.core.json.JsonValue.JsonNull;
import explorer.core.json.JsonValue.JsonNumber;
import explorer.core.json.JsonValue.JsonObject;
import explorer.core.json.JsonValue.JsonString;
import explorer.core.param.ParameterEngine;
import explorer.core.param.ParameterProjection;
import explorer.core.param.ProjectedParameter;
import explorer.core.param.ValidationOutcome;
import explorer.core.run.RunEvent;
import explorer.core.run.RunRejection;
import explorer.core.run.RunRequest;
import explorer.core.run.TeardownOutcome;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Pure Functional Core JSON DTO serializer and preview evaluator for all HTTP/SSE endpoints.
 */
public final class ApiPayloads {

    private ApiPayloads() {}

    public sealed interface PreviewOutcome permits PreviewOutcome.Ready, PreviewOutcome.Rejected {
        record Ready(JsonObject body) implements PreviewOutcome {}

        record Rejected(String error) implements PreviewOutcome {}
    }

    public sealed interface RunParseOutcome permits RunParseOutcome.Parsed, RunParseOutcome.Invalid {
        record Parsed(RunRequest request) implements RunParseOutcome {}

        record Invalid(String error) implements RunParseOutcome {}
    }

    public sealed interface TeardownParseOutcome
            permits TeardownParseOutcome.Parsed, TeardownParseOutcome.Invalid {
        record Parsed(Map<String, Object> paramValues) implements TeardownParseOutcome {
            public Parsed {
                paramValues = Collections.unmodifiableMap(new LinkedHashMap<>(paramValues));
            }
        }

        record Invalid(String error) implements TeardownParseOutcome {}
    }

    public static JsonObject healthJson() {
        return obj("status", str("UP"));
    }

    public static JsonObject versionJson(BuildProvenance provenance, String javaVersion, String osName) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("version", str(provenance.version()));
        fields.put("gitSha", str(provenance.gitSha()));
        fields.put("buildTime", str(provenance.buildTime()));
        fields.put("javaVersion", str(javaVersion));
        fields.put("os", str(osName));
        return new JsonObject(fields);
    }

    public static JsonObject catalogJson(Catalog catalog, List<Profile> profiles) {
        return catalogJson(catalog, profiles, false);
    }

    public static JsonObject catalogJson(Catalog catalog, List<Profile> profiles, boolean teardownSupported) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("features", mapArray(catalog.features(), ApiPayloads::featureJson));
        fields.put("parseErrors", mapArray(catalog.parseErrors(), ApiPayloads::parseErrorJson));
        fields.put("profiles", mapArray(profiles, ApiPayloads::profileJson));
        fields.put("teardownSupported", JsonBoolean.of(teardownSupported));
        return new JsonObject(fields);
    }

    public static JsonObject diagnosticsJson(DiagnosticSnapshot snapshot) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("version", str(snapshot.provenance().version()));
        fields.put("gitSha", str(snapshot.provenance().gitSha()));
        fields.put("buildTime", str(snapshot.provenance().buildTime()));
        fields.put("javaVersion", str(snapshot.javaVersion()));
        fields.put("os", str(snapshot.osName()));
        fields.put("activeRuns", JsonNumber.of(snapshot.activeRuns()));
        fields.put("maxConcurrentRuns", JsonNumber.of(snapshot.maxConcurrentRuns()));
        fields.put("capturedAt", str(snapshot.capturedAt().toString()));
        fields.put("entries", mapArray(snapshot.entries(), ApiPayloads::flightEntryJson));
        return new JsonObject(fields);
    }

    public static PreviewOutcome evaluatePreview(
            String rawBody,
            Catalog catalog,
            List<ParameterResolver> resolvers,
            List<ParameterValidator> validators) {
        Optional<JsonObject> rootOpt = ApiRequestParsers.parseJsonObject(rawBody);
        if (rootOpt.isEmpty()) {
            return new PreviewOutcome.Rejected("Request body must be a valid JSON object");
        }
        Optional<PreviewRequest> parsedOpt = ApiRequestParsers.parsePreviewRequest(rootOpt.get());
        if (parsedOpt.isEmpty()) {
            return new PreviewOutcome.Rejected("Invalid preview request: featureUri and valid scenarioIndex are required");
        }
        return buildPreview(parsedOpt.get(), catalog, resolvers, validators);
    }

    public static RunParseOutcome parseRunRequest(String rawBody, Catalog catalog) {
        return ApiRequestParsers.parseRunRequest(rawBody, catalog);
    }

    public static TeardownParseOutcome parseTeardownRequest(String rawBody) {
        return ApiRequestParsers.parseTeardownRequest(rawBody);
    }

    public static JsonObject teardownOutcomeJson(TeardownOutcome outcome) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("status", str(outcome.status()));
        fields.put("artifacts", artifactsJson(outcome.artifacts()));
        fields.put("logs", mapArray(outcome.logs(), ApiPayloads::teardownLogJson));
        fields.put("error", str(outcome.error()));
        return new JsonObject(fields);
    }

    private static JsonObject teardownLogJson(RunEvent.LogLine logLine) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("timestamp", str(logLine.timestamp().toString()));
        fields.put("level", str(logLine.level()));
        fields.put("logger", str(logLine.logger()));
        fields.put("message", str(logLine.message()));
        return new JsonObject(fields);
    }

    public static int runRejectionStatus(RunRejection rejection) {
        return rejection instanceof RunRejection.Saturated ? 429 : 400;
    }

    public static JsonObject runRejectionJson(RunRejection rejection) {
        return switch (rejection) {
            case RunRejection.Saturated s -> {
                Map<String, JsonValue> fields = new LinkedHashMap<>();
                fields.put("error", str("Concurrency limit reached"));
                fields.put("activeRuns", JsonNumber.of(s.activeRuns()));
                fields.put("maxConcurrentRuns", JsonNumber.of(s.maxConcurrentRuns()));
                yield new JsonObject(fields);
            }
            case RunRejection.InvalidSlice s -> errorJson(s.reason());
            case RunRejection.ScenarioNotFound nf ->
                errorJson("Scenario not found: " + nf.featureUri() + "#" + nf.scenarioIndex());
            case RunRejection.InvalidParameters inv -> {
                Map<String, JsonValue> fields = new LinkedHashMap<>();
                fields.put("error", str("Invalid parameters"));
                fields.put("fieldErrors", stringMapJson(inv.fieldErrors()));
                yield new JsonObject(fields);
            }
        };
    }

    public static JsonObject runEventJson(RunEvent event) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("runId", str(event.runId()));
        populateEventFields(event, fields);
        fields.put("timestamp", str(event.timestamp().toString()));
        return new JsonObject(fields);
    }

    public static JsonObject cancelJson(String runId, boolean cancelled) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("runId", str(runId));
        fields.put("cancelled", JsonBoolean.of(cancelled));
        if (!cancelled) {
            fields.put("error", str("Run not found or already completed"));
        }
        return new JsonObject(fields);
    }

    public static JsonObject errorJson(String message) {
        return obj("error", str(message));
    }

    private static PreviewOutcome buildPreview(
            PreviewRequest req,
            Catalog catalog,
            List<ParameterResolver> resolvers,
            List<ParameterValidator> validators) {
        Optional<FeatureEntry> featureOpt = catalog.findFeature(req.featureUri());
        if (featureOpt.isEmpty()) {
            return new PreviewOutcome.Rejected("Feature not found: " + req.featureUri());
        }
        FeatureEntry feature = featureOpt.get();
        if (req.scenarioIndex() >= feature.scenarios().size()) {
            return new PreviewOutcome.Rejected(
                    "Scenario index out of bounds: " + req.scenarioIndex() + " for " + req.featureUri());
        }
        ScenarioEntry scenario = feature.scenarios().get(req.scenarioIndex());
        int effectiveStopAt = req.stopAtStepProvided() ? req.stopAtStep() : scenario.steps().size();
        SliceOutcome sliceOutcome = SliceSynthesizer.synthesize(feature, scenario, effectiveStopAt, req.overrides());
        if (sliceOutcome instanceof SliceRejection rejection) {
            return new PreviewOutcome.Rejected(rejection.reason());
        }
        BuiltSlice built = (BuiltSlice) sliceOutcome;
        ParameterProjection projection =
                ParameterEngine.resolveAndProject(built.descriptor(), resolvers, req.paramValues());
        ValidationOutcome validation =
                ParameterEngine.validateAndResolve(built.descriptor(), resolvers, validators, req.paramValues());
        Map<String, String> validationErrors =
                validation instanceof ValidationOutcome.Invalid invalid ? invalid.fieldErrors() : Map.of();

        Map<String, JsonValue> response = new LinkedHashMap<>();
        response.put("gherkinText", str(built.gherkinText()));
        response.put("activeStepCount", JsonNumber.of(built.descriptor().activeSteps().size()));
        response.put("parameters", mapArray(projection.parameters(), ApiPayloads::projectedParameterJson));
        response.put("validationErrors", stringMapJson(validationErrors));
        return new PreviewOutcome.Ready(new JsonObject(response));
    }

    private static void populateEventFields(RunEvent event, Map<String, JsonValue> fields) {
        switch (event) {
            case RunEvent.RunStarted rs -> {
                fields.put("featureUri", str(rs.featureUri()));
                fields.put("scenarioName", str(rs.scenarioName()));
                fields.put("stopAtStep", JsonNumber.of(rs.stopAtStep()));
                fields.put("teardownEnabled", JsonBoolean.of(rs.teardownEnabled()));
                fields.put("traceparent", str(rs.traceparent()));
            }
            case RunEvent.StepStarted ss -> {
                fields.put("index", JsonNumber.of(ss.index()));
                fields.put("keyword", str(ss.keyword()));
                fields.put("text", str(ss.text()));
            }
            case RunEvent.StepFinished sf -> {
                fields.put("index", JsonNumber.of(sf.index()));
                fields.put("keyword", str(sf.keyword()));
                fields.put("text", str(sf.text()));
                fields.put("status", str(sf.status().name()));
                fields.put("durationMs", JsonNumber.of(sf.durationMs()));
                fields.put("errorMessage", str(sf.errorMessage()));
                fields.put("stackTrace", str(sf.stackTrace()));
            }
            case RunEvent.LogLine ll -> {
                fields.put("level", str(ll.level()));
                fields.put("logger", str(ll.logger()));
                fields.put("message", str(ll.message()));
            }
            case RunEvent.RunFinished rf -> {
                fields.put("passed", JsonBoolean.of(rf.passed()));
                fields.put("errorMessage", str(rf.errorMessage()));
                fields.put("artifacts", artifactsJson(rf.artifacts()));
            }
            case RunEvent.RunCancelled rc -> {
                fields.put("reason", str(rc.reason()));
                fields.put("artifacts", artifactsJson(rc.artifacts()));
            }
        }
    }

    private static JsonObject featureJson(FeatureEntry feature) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("uri", str(feature.uri()));
        fields.put("name", str(feature.name()));
        fields.put("description", str(feature.description()));
        fields.put("tags", stringListJson(feature.tags()));
        fields.put("scenarios", mapArray(feature.scenarios(), ApiPayloads::scenarioJson));
        return new JsonObject(fields);
    }

    private static JsonObject scenarioJson(ScenarioEntry scenario) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("index", JsonNumber.of(scenario.index()));
        fields.put("name", str(scenario.name()));
        fields.put("description", str(scenario.description()));
        fields.put("ruleName", str(scenario.ruleName()));
        fields.put("effectiveTags", stringListJson(scenario.effectiveTags()));
        fields.put("steps", mapArray(scenario.steps(), ApiPayloads::stepJson));
        fields.put("examples", mapArray(scenario.examples(), ApiPayloads::exampleRowJson));
        return new JsonObject(fields);
    }

    private static JsonObject stepJson(StepDescriptor step) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("index", JsonNumber.of(step.index()));
        fields.put("background", JsonBoolean.of(step.background()));
        fields.put("keyword", str(step.keyword()));
        fields.put("text", str(step.text()));
        fields.put("rawDataTable", mapArray(step.rawDataTable(), ApiPayloads::stringListJson));
        fields.put("docString", step.docString().isPresent() ? str(step.docString().get()) : JsonNull.INSTANCE);
        return new JsonObject(fields);
    }

    private static JsonObject exampleRowJson(ExampleRow row) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("index", JsonNumber.of(row.index()));
        fields.put("tags", stringListJson(row.tags()));
        fields.put("values", stringMapJson(row.values()));
        return new JsonObject(fields);
    }

    private static JsonObject parseErrorJson(CatalogParseError err) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("uri", str(err.uri()));
        fields.put("line", JsonNumber.of(err.line()));
        fields.put("column", JsonNumber.of(err.column()));
        fields.put("message", str(err.message()));
        return new JsonObject(fields);
    }

    private static JsonObject profileJson(Profile profile) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("id", str(profile.id()));
        fields.put("name", str(profile.name()));
        fields.put("description", str(profile.description()));
        fields.put("values", JsonCodec.fromJavaValue(profile.values()));
        return new JsonObject(fields);
    }

    private static JsonObject projectedParameterJson(ProjectedParameter param) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("name", str(param.name()));
        fields.put("label", str(param.label()));
        fields.put("description", str(param.description()));
        fields.put("type", str(param.type().name()));
        fields.put("visibility", str(param.visibility().name()));
        fields.put(
                "defaultValue",
                param.defaultValue().isPresent()
                        ? JsonCodec.fromJavaValue(param.defaultValue().get())
                        : JsonNull.INSTANCE);
        fields.put("options", stringListJson(param.options()));
        fields.put("pattern", str(param.pattern()));
        fields.put("sourceTag", str(param.sourceTag()));
        return new JsonObject(fields);
    }

    private static JsonObject flightEntryJson(FlightEntry entry) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("timestamp", str(entry.timestamp().toString()));
        fields.put("kind", str(entry.kind()));
        fields.put("summary", str(entry.summary()));
        fields.put("error", str(entry.error()));
        return new JsonObject(fields);
    }

    private static JsonArray artifactsJson(List<Artifact> artifacts) {
        List<JsonValue> items = new ArrayList<>(artifacts.size());
        for (Artifact artifact : artifacts) {
            Map<String, JsonValue> fields = new LinkedHashMap<>();
            fields.put("label", str(artifact.label()));
            switch (artifact) {
                case Artifact.Value v -> {
                    fields.put("kind", str("VALUE"));
                    fields.put("value", str(v.value()));
                }
                case Artifact.Link l -> {
                    fields.put("kind", str("LINK"));
                    fields.put("url", str(l.url()));
                }
            }
            items.add(new JsonObject(fields));
        }
        return new JsonArray(items);
    }

    private static <T> JsonArray mapArray(List<T> items, Function<T, ? extends JsonValue> mapper) {
        List<JsonValue> out = new ArrayList<>(items.size());
        for (T item : items) {
            out.add(mapper.apply(item));
        }
        return new JsonArray(out);
    }

    private static JsonArray stringListJson(List<String> values) {
        return mapArray(values, ApiPayloads::str);
    }

    private static JsonObject stringMapJson(Map<String, String> map) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : map.entrySet()) {
            fields.put(entry.getKey(), str(entry.getValue()));
        }
        return new JsonObject(fields);
    }

    private static JsonString str(String value) {
        return new JsonString(value);
    }

    private static JsonObject obj(String key, JsonValue value) {
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put(key, value);
        return new JsonObject(fields);
    }
}
