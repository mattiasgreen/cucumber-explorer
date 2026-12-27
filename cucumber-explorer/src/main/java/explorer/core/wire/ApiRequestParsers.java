package explorer.core.wire;

import explorer.core.catalog.Catalog;
import explorer.core.catalog.FeatureEntry;
import explorer.core.catalog.SliceOverrides;
import explorer.core.json.JsonCodec;
import explorer.core.json.JsonParseOutcome;
import explorer.core.json.JsonValue;
import explorer.core.json.JsonValue.JsonArray;
import explorer.core.json.JsonValue.JsonNull;
import explorer.core.json.JsonValue.JsonObject;
import explorer.core.json.JsonValue.JsonString;
import explorer.core.run.RunRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Package-private request JSON parsers for {@code /api/preview} and {@code /api/runs}.
 */
final class ApiRequestParsers {

    private ApiRequestParsers() {}

    static Optional<JsonObject> parseJsonObject(String rawBody) {
        JsonParseOutcome parsed = JsonCodec.parse(rawBody);
        if (parsed instanceof JsonParseOutcome.Parsed p && p.value() instanceof JsonObject obj) {
            return Optional.of(obj);
        }
        return Optional.empty();
    }

    static Optional<PreviewRequest> parsePreviewRequest(JsonObject root) {
        Optional<String> featureUriOpt = root.string("featureUri");
        if (featureUriOpt.isEmpty() || featureUriOpt.get().isBlank()) {
            return Optional.empty();
        }
        int scenarioIndex = root.intValue("scenarioIndex").orElse(0);
        if (scenarioIndex < 0) {
            return Optional.empty();
        }
        boolean stopProvided = root.get("stopAtStep").isPresent();
        int stopAtStep = 0;
        if (stopProvided) {
            Optional<Integer> stopOpt = root.intValue("stopAtStep");
            if (stopOpt.isEmpty()) {
                return Optional.empty();
            }
            stopAtStep = stopOpt.get();
        }
        Optional<SliceOverrides> overrides = parseOverrides(root);
        Optional<Map<String, Object>> paramValues = parseParamValues(root);
        if (overrides.isEmpty() || paramValues.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new PreviewRequest(
                featureUriOpt.get(), scenarioIndex, stopAtStep, stopProvided, overrides.get(), paramValues.get()));
    }

    static ApiPayloads.RunParseOutcome parseRunRequest(String rawBody, Catalog catalog) {
        Optional<JsonObject> rootOpt = parseJsonObject(rawBody);
        if (rootOpt.isEmpty()) {
            return new ApiPayloads.RunParseOutcome.Invalid("Request body must be a valid JSON object");
        }
        JsonObject root = rootOpt.get();
        Optional<String> featureUriOpt = root.string("featureUri");
        if (featureUriOpt.isEmpty() || featureUriOpt.get().isBlank()) {
            return new ApiPayloads.RunParseOutcome.Invalid("Missing or blank featureUri");
        }
        int scenarioIndex = root.intValue("scenarioIndex").orElse(0);
        if (scenarioIndex < 0) {
            return new ApiPayloads.RunParseOutcome.Invalid("scenarioIndex must be >= 0");
        }
        Optional<SliceOverrides> overridesOpt = parseOverrides(root);
        if (overridesOpt.isEmpty()) {
            return new ApiPayloads.RunParseOutcome.Invalid("Invalid overrides payload");
        }
        Optional<Map<String, Object>> paramValuesOpt = parseParamValues(root);
        if (paramValuesOpt.isEmpty()) {
            return new ApiPayloads.RunParseOutcome.Invalid("paramValues must be a JSON object");
        }
        Optional<Integer> stopStepOpt = resolveRunStopStep(root, catalog, featureUriOpt.get(), scenarioIndex);
        if (stopStepOpt.isEmpty()) {
            return new ApiPayloads.RunParseOutcome.Invalid("stopAtStep must be an integer");
        }
        boolean teardownEnabled = root.booleanValue("teardownEnabled").orElse(false);
        boolean resetToBaselineBeforeRun =
                root.booleanValue("resetToBaselineBeforeRun").orElse(false);
        return new ApiPayloads.RunParseOutcome.Parsed(new RunRequest(
                featureUriOpt.get(),
                scenarioIndex,
                stopStepOpt.get(),
                overridesOpt.get(),
                paramValuesOpt.get(),
                teardownEnabled,
                resetToBaselineBeforeRun));
    }

    static ApiPayloads.BaselineParseOutcome parseBaselineRequest(String rawBody) {
        Optional<JsonObject> rootOpt = parseJsonObject(rawBody);
        if (rootOpt.isEmpty()) {
            return new ApiPayloads.BaselineParseOutcome.Invalid("Request body must be a valid JSON object");
        }
        Optional<Map<String, Object>> paramValuesOpt = parseParamValues(rootOpt.get());
        if (paramValuesOpt.isEmpty()) {
            return new ApiPayloads.BaselineParseOutcome.Invalid("paramValues must be a JSON object");
        }
        return new ApiPayloads.BaselineParseOutcome.Parsed(paramValuesOpt.get());
    }

    private static Optional<Integer> resolveRunStopStep(
            JsonObject root, Catalog catalog, String featureUri, int scenarioIndex) {
        if (root.get("stopAtStep").isPresent()) {
            return root.intValue("stopAtStep");
        }
        Optional<FeatureEntry> feature = catalog.findFeature(featureUri);
        if (feature.isEmpty() || scenarioIndex >= feature.get().scenarios().size()) {
            return Optional.of(1);
        }
        return Optional.of(Math.max(1, feature.get().scenarios().get(scenarioIndex).steps().size()));
    }

    private static Optional<SliceOverrides> parseOverrides(JsonObject root) {
        int exampleIndex = 0;
        if (root.get("exampleIndex").isPresent()) {
            Optional<Integer> idx = root.intValue("exampleIndex");
            if (idx.isEmpty() || idx.get() < 0) {
                return Optional.empty();
            }
            exampleIndex = idx.get();
        }
        Optional<Map<String, String>> exampleOverrides = parseStringMapField(root, "exampleOverrides");
        Optional<Map<Integer, List<List<String>>>> dataTableOverrides =
                parseIntKeyedObjectField(root, "dataTableOverrides", ApiRequestParsers::parseStringMatrix);
        Optional<Map<Integer, String>> docStringOverrides = parseIntKeyedObjectField(
                root, "docStringOverrides", val -> val instanceof JsonString s ? Optional.of(s.value()) : Optional.empty());
        if (exampleOverrides.isEmpty() || dataTableOverrides.isEmpty() || docStringOverrides.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new SliceOverrides(
                exampleIndex, exampleOverrides.get(), dataTableOverrides.get(), docStringOverrides.get()));
    }

    private static Optional<Map<String, String>> parseStringMapField(JsonObject root, String key) {
        return parseObjectField(root, key, mapObj -> {
            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<String, JsonValue> entry : mapObj.fields().entrySet()) {
                if (!(entry.getValue() instanceof JsonString s)) {
                    return Optional.empty();
                }
                out.put(entry.getKey(), s.value());
            }
            return Optional.of(out);
        });
    }

    private static Optional<Map<String, Object>> parseParamValues(JsonObject root) {
        return parseObjectField(root, "paramValues", mapObj -> {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<String, JsonValue> entry : mapObj.fields().entrySet()) {
                if (!(entry.getValue() instanceof JsonNull)) {
                    out.put(entry.getKey(), JsonCodec.toJavaValue(entry.getValue()));
                }
            }
            return Optional.of(out);
        });
    }

    private static <K, V> Optional<Map<K, V>> parseObjectField(
            JsonObject root, String key, Function<JsonObject, Optional<Map<K, V>>> decoder) {
        Optional<JsonValue> field = root.get(key);
        if (field.isEmpty() || field.get() instanceof JsonNull) {
            return Optional.of(Map.of());
        }
        if (!(field.get() instanceof JsonObject mapObj)) {
            return Optional.empty();
        }
        return decoder.apply(mapObj);
    }

    private static <V> Optional<Map<Integer, V>> parseIntKeyedObjectField(
            JsonObject root, String key, Function<JsonValue, Optional<V>> valueDecoder) {
        return parseObjectField(root, key, mapObj -> {
            Map<Integer, V> out = new LinkedHashMap<>();
            for (Map.Entry<String, JsonValue> entry : mapObj.fields().entrySet()) {
                Optional<Integer> stepIdx = parsePositiveIntKey(entry.getKey());
                Optional<V> decoded = valueDecoder.apply(entry.getValue());
                if (stepIdx.isEmpty() || decoded.isEmpty()) {
                    return Optional.empty();
                }
                out.put(stepIdx.get(), decoded.get());
            }
            return Optional.of(out);
        });
    }

    private static Optional<List<List<String>>> parseStringMatrix(JsonValue value) {
        if (!(value instanceof JsonArray rowsArr)) {
            return Optional.empty();
        }
        List<List<String>> rows = new ArrayList<>(rowsArr.elements().size());
        for (JsonValue rowVal : rowsArr.elements()) {
            Optional<List<String>> row = parseStringRow(rowVal);
            if (row.isEmpty()) {
                return Optional.empty();
            }
            rows.add(row.get());
        }
        return Optional.of(List.copyOf(rows));
    }

    private static Optional<List<String>> parseStringRow(JsonValue rowVal) {
        if (!(rowVal instanceof JsonArray cellArr)) {
            return Optional.empty();
        }
        List<String> cells = new ArrayList<>(cellArr.elements().size());
        for (JsonValue cellVal : cellArr.elements()) {
            if (!(cellVal instanceof JsonString s)) {
                return Optional.empty();
            }
            cells.add(s.value());
        }
        return Optional.of(List.copyOf(cells));
    }

    private static Optional<Integer> parsePositiveIntKey(String raw) {
        try {
            int val = Integer.parseInt(raw);
            return val >= 1 ? Optional.of(val) : Optional.empty();
        } catch (NumberFormatException ignored) {
            return Optional.empty();
        }
    }
}
