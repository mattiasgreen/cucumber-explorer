package explorer.core.telemetry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TelemetryModelTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");

    @Test
    void sanitizerLeavesCleanTextUntouchedAndStripsCrlf() {
        String clean = "clean text";
        assertSame(clean, TelemetrySanitizer.sanitize(clean));
        assertEquals("a b c  d", TelemetrySanitizer.sanitize("a\rb\nc\r\nd"));
    }

    @Test
    void traceContextFormatsW3cTraceparentAndValidatesHex() {
        TraceContext ctx = TraceContext.fromUuids(
                "4BF92F35-77B3-4DA6-A3CE-929D0E0E4736", "00F067AA-0BA9-02B7-1111-222233334444");
        assertEquals("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01", ctx.toTraceparent());

        assertThrows(IllegalArgumentException.class, () -> new TraceContext("short", "00f067aa0ba902b7", "01"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TraceContext("zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz", "00f067aa0ba902b7", "01"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TraceContext("4bf92f3577b34da6a3ce929d0e0e4736", "short", "01"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TraceContext("4bf92f3577b34da6a3ce929d0e0e4736", "00f067aa0ba902b7", "1"));
    }

    @Test
    void metricSampleSanitizesAndValidatesFields() {
        MetricSample sample = new MetricSample(
                "explorer_runs\n_total",
                MetricSample.Kind.COUNTER,
                1.0,
                Map.of("outcome\r", "SUCCEEDED\n", "  ", "ignored"),
                NOW);
        assertEquals("explorer_runs _total", sample.name());
        assertEquals(Map.of("outcome", "SUCCEEDED "), sample.labels());

        assertThrows(
                IllegalArgumentException.class,
                () -> new MetricSample("  ", MetricSample.Kind.COUNTER, 1.0, Map.of(), NOW));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MetricSample("m", MetricSample.Kind.GAUGE, Double.NaN, Map.of(), NOW));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MetricSample("m", MetricSample.Kind.HISTOGRAM, Double.POSITIVE_INFINITY, Map.of(), NOW));
    }

    @Test
    void wideEventSanitizesFieldsAndDerivesRedUseMetrics() {
        RunTelemetryEvent event = new RunTelemetryEvent(
                "run-1\n",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                "features/a.feature\r",
                "Scenario\nName",
                2,
                false,
                "SUCCEEDED",
                125L,
                new RunTelemetryEvent.StepCounts(2, 0, 0),
                3,
                1,
                4,
                "err\r\nline",
                NOW);
        assertEquals("run-1 ", event.runId());
        assertEquals("Scenario Name", event.scenarioName());
        assertEquals("err  line", event.errorSummary());

        List<MetricSample> metrics = event.toRedUseMetrics();
        assertEquals(3, metrics.size());
        assertEquals("explorer_runs_total", metrics.get(0).name());
        assertEquals(MetricSample.Kind.COUNTER, metrics.get(0).kind());
        assertEquals(Map.of("outcome", "SUCCEEDED"), metrics.get(0).labels());
        assertEquals("explorer_run_duration_ms", metrics.get(1).name());
        assertEquals(125.0, metrics.get(1).value());
        assertEquals("explorer_runs_active", metrics.get(2).name());
        assertEquals(1.0, metrics.get(2).value());
        assertEquals(Map.of("max", "4"), metrics.get(2).labels());

        assertThrows(IllegalArgumentException.class, () -> new RunTelemetryEvent.StepCounts(-1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new RunTelemetryEvent.StepCounts(0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new RunTelemetryEvent.StepCounts(0, 0, -1));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RunTelemetryEvent(
                        "r", "t", "f", "s", 1, false, "OK", -1L, RunTelemetryEvent.StepCounts.ZERO, 0, 0, 1, "", NOW));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RunTelemetryEvent(
                        "r", "t", "f", "s", 1, false, "OK", 0L, RunTelemetryEvent.StepCounts.ZERO, -1, 0, 1, "", NOW));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RunTelemetryEvent(
                        "r", "t", "f", "s", 1, false, "OK", 0L, RunTelemetryEvent.StepCounts.ZERO, 0, -1, 1, "", NOW));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RunTelemetryEvent(
                        "r", "t", "f", "s", 1, false, "OK", 0L, RunTelemetryEvent.StepCounts.ZERO, 0, 0, 0, "", NOW));
    }
}
