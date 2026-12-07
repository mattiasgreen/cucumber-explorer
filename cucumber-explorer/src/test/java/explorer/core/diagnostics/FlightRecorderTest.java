package explorer.core.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import explorer.api.Secret;
import explorer.core.common.BuildProvenance;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class FlightRecorderTest {

    private static final Instant T0 = Instant.parse("2026-04-01T12:00:00Z");

    @Test
    void evictsOldestEntriesWhenCapacityIsExceeded() {
        FlightRecorderState state = FlightRecorderState.empty(3);
        for (int i = 1; i <= 5; i++) {
            state = state.append(T0.plusSeconds(i), "http", "req-" + i, "");
        }

        assertEquals(3, state.entries().size());
        assertEquals("req-3", state.entries().get(0).summary());
        assertEquals("req-4", state.entries().get(1).summary());
        assertEquals("req-5", state.entries().get(2).summary());
    }

    @Test
    void constructorTruncatesOversizedEntryList() {
        List<FlightEntry> entries = List.of(
                new FlightEntry(T0, "a", "one", ""),
                new FlightEntry(T0, "a", "two", ""),
                new FlightEntry(T0, "a", "three", ""));
        FlightRecorderState state = new FlightRecorderState(2, entries);
        assertEquals(2, state.entries().size());
        assertEquals("two", state.entries().get(0).summary());
        assertEquals("three", state.entries().get(1).summary());
    }

    @Test
    void scrubsSecretsAuthHeadersQueryTokensHomePathsAndIpv4() {
        assertEquals("[REDACTED]", DiagnosticRedactor.redactObject(new Secret<>("super-secret-123")));
        assertEquals("", DiagnosticRedactor.redactObject(null));

        String raw = "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.abc "
                + "https://svc.internal/api?access_token=tok123&ok=1 "
                + "file C:\\Users\\alice\\repo\\a.feature "
                + "unix /Users/bob/work/b.feature /home/carol/c.feature "
                + "host 10.24.55.12 password=hunter2\r\nnext";

        String redacted = DiagnosticRedactor.redact(raw);
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiJ9"), redacted);
        assertFalse(redacted.contains("tok123"), redacted);
        assertFalse(redacted.contains("alice"), redacted);
        assertFalse(redacted.contains("bob"), redacted);
        assertFalse(redacted.contains("carol"), redacted);
        assertFalse(redacted.contains("10.24.55.12"), redacted);
        assertFalse(redacted.contains("hunter2"), redacted);
        assertFalse(redacted.contains("\n"), redacted);
        assertFalse(redacted.contains("\r"), redacted);
        assertTrue(redacted.contains("[REDACTED]"), redacted);
        assertTrue(redacted.contains("<HOME>"), redacted);
        assertTrue(redacted.contains("<IP>"), redacted);
        assertTrue(redacted.contains("&ok=1"), redacted);
    }

    @Test
    void buildsAnonymizedDiagnosticSnapshot() {
        FlightRecorderState state = FlightRecorderState.empty()
                .append(T0, "run", "failed at C:\\Users\\mag\\dev", "Bearer topsecret12345");
        BuildProvenance provenance = new BuildProvenance("1.0.0", "abc123", "2026-04-01T00:00:00Z");

        DiagnosticSnapshot snapshot = state.toAnonymizedSnapshot(provenance, "21.0.2", "Windows 11", 1, 4, T0);
        assertEquals(provenance, snapshot.provenance());
        assertEquals("21.0.2", snapshot.javaVersion());
        assertEquals("Windows 11", snapshot.osName());
        assertEquals(1, snapshot.activeRuns());
        assertEquals(4, snapshot.maxConcurrentRuns());
        assertEquals(1, snapshot.entries().size());
        assertFalse(snapshot.entries().get(0).summary().contains("mag"));
        assertFalse(snapshot.entries().get(0).error().contains("topsecret12345"));
    }

    @Test
    void rejectsInvalidCapacitiesAndCounts() {
        assertThrows(IllegalArgumentException.class, () -> FlightRecorderState.empty(0));
        BuildProvenance provenance = new BuildProvenance("1.0.0", "abc123", "2026-04-01T00:00:00Z");
        assertThrows(
                IllegalArgumentException.class,
                () -> new DiagnosticSnapshot(provenance, "21", "Linux", -1, 4, T0, List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new DiagnosticSnapshot(provenance, "21", "Linux", 0, 0, T0, List.of()));
    }
}
