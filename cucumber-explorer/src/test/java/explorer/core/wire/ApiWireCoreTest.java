package explorer.core.wire;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.api.Artifact;
import explorer.api.ParameterResolver;
import explorer.api.Profile;
import explorer.api.RunParameter;
import explorer.api.Secret;
import explorer.core.catalog.Catalog;
import explorer.core.catalog.CatalogIndexer;
import explorer.core.catalog.FeatureText;
import explorer.core.common.BuildProvenance;
import explorer.core.diagnostics.FlightRecorderState;
import explorer.core.json.JsonCodec;
import explorer.core.json.JsonValue;
import explorer.core.run.BaselineOutcome;
import explorer.core.run.RunEvent;
import explorer.core.run.RunRejection;
import explorer.core.run.StepStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ApiWireCoreTest {

    private static final Instant T0 = Instant.parse("2026-04-01T12:00:00Z");

    private static final Catalog SAMPLE_CATALOG = CatalogIndexer.index(List.of(new FeatureText(
            "classpath:orders.feature",
            """
            Feature: Orders
              Scenario Outline: Create order
                Given a user "<role>"
                When they submit an order
                Then the order is confirmed

                Examples:
                  | role  |
                  | admin |
                  | guest |
            """)));

    @Test
    void serverConfigAppliesEnvironmentOverridesAndValidatesBounds() {
        ServerConfig cfg = ServerConfig.resolve(
                "127.0.0.1",
                8090,
                List.of("local.dev"),
                4,
                Map.of(
                        ServerConfig.ENV_BIND_HOST, "0.0.0.0",
                        ServerConfig.ENV_PORT, "9100",
                        ServerConfig.ENV_ALLOWED_HOSTS, "explorer.internal, qa.internal "));

        assertEquals("0.0.0.0", cfg.bindHost());
        assertEquals(9100, cfg.port());
        assertEquals(List.of("local.dev", "explorer.internal", "qa.internal"), cfg.allowedHosts());
        assertEquals(4, cfg.maxConcurrentRuns());

        assertThrows(
                IllegalArgumentException.class,
                () -> ServerConfig.resolve("127.0.0.1", 8090, List.of(), 4, Map.of(ServerConfig.ENV_PORT, "abc")));
        assertThrows(IllegalArgumentException.class, () -> new ServerConfig("127.0.0.1", -1, List.of(), 4));
        assertThrows(IllegalArgumentException.class, () -> new ServerConfig("127.0.0.1", 70000, List.of(), 4));
        assertThrows(IllegalArgumentException.class, () -> new ServerConfig(" ", 8090, List.of(), 4));
        assertThrows(IllegalArgumentException.class, () -> new ServerConfig("127.0.0.1", 8090, List.of(), 0));
    }

    @Test
    void securityPolicyValidatesHostAndOriginHeaders() {
        HttpSecurityPolicy policy = new HttpSecurityPolicy("127.0.0.1", List.of("explorer.internal"));

        assertTrue(policy.isAllowedHostHeader("127.0.0.1:8090"));
        assertTrue(policy.isAllowedHostHeader("localhost:8090"));
        assertTrue(policy.isAllowedHostHeader("[::1]:8090"));
        assertTrue(policy.isAllowedHostHeader("explorer.internal"));
        assertTrue(policy.isAllowedHostHeader("EXPLORER.INTERNAL:443"));
        assertFalse(policy.isAllowedHostHeader(""));
        assertFalse(policy.isAllowedHostHeader("evil.example.com:8090"));
        assertFalse(policy.isAllowedHostHeader("localhost:99999"));
        assertFalse(policy.isAllowedHostHeader("localhost:abc"));
        assertFalse(policy.isAllowedHostHeader("[::1"));

        assertTrue(policy.isAllowedOriginHeader("GET", "https://evil.example.com"));
        assertTrue(policy.isAllowedOriginHeader("POST", ""));
        assertTrue(policy.isAllowedOriginHeader("POST", "http://127.0.0.1:8090"));
        assertTrue(policy.isAllowedOriginHeader("POST", "https://explorer.internal"));
        assertFalse(policy.isAllowedOriginHeader("POST", "null"));
        assertFalse(policy.isAllowedOriginHeader("POST", "https://evil.example.com"));
        assertFalse(policy.isAllowedOriginHeader("DELETE", "ftp://localhost"));
        assertFalse(policy.isAllowedOriginHeader("POST", "http://localhost:8090/path"));
    }

    @Test
    void staticAssetPathNormalizesAndRejectsPathTraversal() {
        StaticAssetPath.Resolved root =
                assertInstanceOf(StaticAssetPath.Resolved.class, StaticAssetPath.resolve("/"));
        assertEquals("index.html", root.resourcePath());
        assertEquals("text/html; charset=utf-8", root.contentType());

        StaticAssetPath.Resolved js =
                assertInstanceOf(StaticAssetPath.Resolved.class, StaticAssetPath.resolve("/app.js"));
        assertEquals("app.js", js.resourcePath());
        assertEquals("text/javascript; charset=utf-8", js.contentType());

        assertEquals("text/css; charset=utf-8", StaticAssetPath.contentTypeFor("a.css"));
        assertEquals("image/svg+xml", StaticAssetPath.contentTypeFor("icon.svg"));
        assertEquals("application/json; charset=utf-8", StaticAssetPath.contentTypeFor("data.json"));
        assertEquals("image/png", StaticAssetPath.contentTypeFor("img.png"));
        assertEquals("image/x-icon", StaticAssetPath.contentTypeFor("favicon.ico"));
        assertEquals("application/octet-stream", StaticAssetPath.contentTypeFor("file.bin"));

        for (String bad : List.of("/../secret.txt", "/assets/%2e%2e/x", "/a\\b", "/a//b", "/a\0b")) {
            assertInstanceOf(StaticAssetPath.Forbidden.class, StaticAssetPath.resolve(bad), "Expected 403 for " + bad);
        }
    }

    @Test
    void evaluatesPreviewAndSerializesCatalogDiagnosticsAndRunEvents() {
        ParameterResolver resolver = slice -> List.of(
                RunParameter.string("env").label("Environment").required(true).build());
        String previewBody =
                """
                {
                  "featureUri": "classpath:orders.feature",
                  "scenarioIndex": 0,
                  "exampleIndex": 1,
                  "exampleOverrides": {"role": "auditor"},
                  "stopAtStep": 2,
                  "paramValues": {}
                }
                """;
        ApiPayloads.PreviewOutcome preview =
                ApiPayloads.evaluatePreview(previewBody, SAMPLE_CATALOG, List.of(resolver), List.of());
        ApiPayloads.PreviewOutcome.Ready ready = assertInstanceOf(ApiPayloads.PreviewOutcome.Ready.class, preview);
        assertEquals(2, ready.body().intValue("activeStepCount").orElseThrow());
        assertTrue(ready.body().string("gherkinText").orElseThrow().contains("auditor"));
        assertTrue(ready.body().object("validationErrors").orElseThrow().get("env").isPresent());

        assertInstanceOf(
                ApiPayloads.PreviewOutcome.Rejected.class,
                ApiPayloads.evaluatePreview("{bad", SAMPLE_CATALOG, List.of(), List.of()));
        assertInstanceOf(
                ApiPayloads.PreviewOutcome.Rejected.class,
                ApiPayloads.evaluatePreview(
                        "{\"featureUri\":\"missing.feature\",\"scenarioIndex\":0}",
                        SAMPLE_CATALOG,
                        List.of(),
                        List.of()));

        Profile profile = new Profile("dev", "Dev", "Local", Map.of("env", "dev", "key", new Secret<>("hidden")));
        JsonValue.JsonObject catalogJson = ApiPayloads.catalogJson(SAMPLE_CATALOG, List.of(profile));
        String catalogStr = JsonCodec.stringify(catalogJson);
        assertTrue(catalogStr.contains("classpath:orders.feature"));
        assertFalse(catalogStr.contains("hidden"));

        BuildProvenance prov = new BuildProvenance("1.0.0", "abc", "2026-04-01T00:00:00Z");
        JsonValue.JsonObject versionJson = ApiPayloads.versionJson(prov, "21", "Linux");
        assertEquals("1.0.0", versionJson.string("version").orElseThrow());

        JsonValue.JsonObject diagJson = ApiPayloads.diagnosticsJson(
                FlightRecorderState.empty().append(T0, "http", "GET /health", "").toAnonymizedSnapshot(prov, "21", "Linux", 0, 4, T0));
        assertEquals(1, diagJson.array("entries").orElseThrow().elements().size());

        assertEquals(429, ApiPayloads.runRejectionStatus(new RunRejection.Saturated(4, 4)));
        assertEquals(400, ApiPayloads.runRejectionStatus(new RunRejection.InvalidParameters(Map.of("env", "required"))));
        assertEquals(400, ApiPayloads.runRejectionStatus(new RunRejection.InvalidSlice("bad")));
        assertEquals(400, ApiPayloads.runRejectionStatus(new RunRejection.ScenarioNotFound("a.feature", 0)));

        List<RunEvent> events = List.of(
                new RunEvent.RunStarted("r1", "a.feature", "S", 2, false, "00-1-2-01", T0),
                new RunEvent.StepStarted("r1", 1, "Given", "step", T0),
                new RunEvent.StepFinished("r1", 1, "Given", "step", StepStatus.PASSED, 5L, "", "", T0),
                new RunEvent.LogLine("r1", "INFO", "app", "hello", T0),
                new RunEvent.RunFinished(
                        "r1",
                        true,
                        "",
                        List.of(new Artifact.Value("ID", "42"), new Artifact.Link("UI", "http://localhost")),
                        T0),
                new RunEvent.RunCancelled("r1", "cancelled", List.of(), T0));
        for (RunEvent ev : events) {
            JsonValue.JsonObject json = ApiPayloads.runEventJson(ev);
            assertEquals("r1", json.string("runId").orElseThrow());
        }
    }

    @Test
    void parsesRunRequestAndRejectsMalformedPayloads() {
        ApiPayloads.RunParseOutcome ok = ApiPayloads.parseRunRequest(
                """
                {
                  "featureUri": "classpath:orders.feature",
                  "scenarioIndex": 0,
                  "dataTableOverrides": {"1": [["a", "b"]]},
                  "docStringOverrides": {"2": "hello"},
                  "paramValues": {"env": "qa"},
                  "teardownEnabled": true,
                  "resetToBaselineBeforeRun": true
                }
                """,
                SAMPLE_CATALOG);
        ApiPayloads.RunParseOutcome.Parsed parsed = assertInstanceOf(ApiPayloads.RunParseOutcome.Parsed.class, ok);
        assertEquals(3, parsed.request().stopAtStep());
        assertTrue(parsed.request().teardownEnabled());
        assertTrue(parsed.request().resetToBaselineBeforeRun());
        assertEquals(List.of(List.of("a", "b")), parsed.request().overrides().dataTableOverrides().get(1));
        assertEquals("hello", parsed.request().overrides().docStringOverrides().get(2));

        ApiPayloads.RunParseOutcome defaultFlags = ApiPayloads.parseRunRequest(
                "{\"featureUri\":\"classpath:orders.feature\",\"scenarioIndex\":0}", SAMPLE_CATALOG);
        ApiPayloads.RunParseOutcome.Parsed parsedDefaults =
                assertInstanceOf(ApiPayloads.RunParseOutcome.Parsed.class, defaultFlags);
        assertFalse(parsedDefaults.request().teardownEnabled());
        assertFalse(parsedDefaults.request().resetToBaselineBeforeRun());

        assertInstanceOf(ApiPayloads.RunParseOutcome.Invalid.class, ApiPayloads.parseRunRequest("{", SAMPLE_CATALOG));
        assertInstanceOf(
                ApiPayloads.RunParseOutcome.Invalid.class,
                ApiPayloads.parseRunRequest("{\"featureUri\":\"\"}", SAMPLE_CATALOG));
        assertInstanceOf(
                ApiPayloads.RunParseOutcome.Invalid.class,
                ApiPayloads.parseRunRequest(
                        "{\"featureUri\":\"classpath:orders.feature\",\"stopAtStep\":\"bad\"}", SAMPLE_CATALOG));
        assertInstanceOf(
                ApiPayloads.RunParseOutcome.Invalid.class,
                ApiPayloads.parseRunRequest(
                        "{\"featureUri\":\"classpath:orders.feature\",\"dataTableOverrides\":{\"0\":[]}}",
                        SAMPLE_CATALOG));
    }

    @Test
    void parsesBaselineRequestsAndSerializesBaselineOutcomeAndCatalogSupportFlag() {
        ApiPayloads.BaselineParseOutcome ok =
                ApiPayloads.parseBaselineRequest("{\"paramValues\":{\"customerId\":\"CUST-1\",\"tags\":[\"a\"]}}");
        ApiPayloads.BaselineParseOutcome.Parsed parsed =
                assertInstanceOf(ApiPayloads.BaselineParseOutcome.Parsed.class, ok);
        assertEquals("CUST-1", parsed.paramValues().get("customerId"));
        assertEquals(List.of("a"), parsed.paramValues().get("tags"));

        ApiPayloads.BaselineParseOutcome emptyOk = ApiPayloads.parseBaselineRequest("{}");
        assertTrue(assertInstanceOf(ApiPayloads.BaselineParseOutcome.Parsed.class, emptyOk)
                .paramValues()
                .isEmpty());

        assertInstanceOf(ApiPayloads.BaselineParseOutcome.Invalid.class, ApiPayloads.parseBaselineRequest("{bad"));
        assertInstanceOf(
                ApiPayloads.BaselineParseOutcome.Invalid.class,
                ApiPayloads.parseBaselineRequest("{\"paramValues\":\"not-an-object\"}"));

        BaselineOutcome succeeded = new BaselineOutcome(
                true,
                List.of(new Artifact.Value("Removed", "3 claims")),
                List.of(new RunEvent.LogLine("baseline", "INFO", "baseline.test", "Converged CUST-1", T0)),
                "");
        JsonValue.JsonObject okJson = ApiPayloads.baselineOutcomeJson(succeeded);
        assertEquals("SUCCEEDED", okJson.string("status").orElseThrow());
        assertEquals(1, okJson.array("artifacts").orElseThrow().elements().size());
        assertEquals(1, okJson.array("logs").orElseThrow().elements().size());
        assertEquals("", okJson.string("error").orElseThrow());

        BaselineOutcome failed = new BaselineOutcome(false, List.of(), List.of(), "Portal unavailable");
        JsonValue.JsonObject failJson = ApiPayloads.baselineOutcomeJson(failed);
        assertEquals("FAILED", failJson.string("status").orElseThrow());
        assertEquals("Portal unavailable", failJson.string("error").orElseThrow());

        JsonValue.JsonObject catalogSupported = ApiPayloads.catalogJson(SAMPLE_CATALOG, List.of(), true);
        assertTrue(catalogSupported.booleanValue("baselineSupported").orElseThrow());
        JsonValue.JsonObject catalogUnsupported = ApiPayloads.catalogJson(SAMPLE_CATALOG, List.of(), false);
        assertFalse(catalogUnsupported.booleanValue("baselineSupported").orElseThrow());
    }
}
