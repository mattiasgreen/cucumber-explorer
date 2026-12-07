package explorer.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ExplorerLogBridgeTest {

    @Test
    void emitIsFastNoOpWhenInactive() {
        assertFalse(ExplorerContext.current().isActive());
        // Should not throw or require any setup when inactive.
        ExplorerLogBridge.emit("INFO", "com.example.App", "ci message");
    }

    @Test
    void routesToActiveSinkWithCrlfSanitization() {
        List<String> captured = Collections.synchronizedList(new ArrayList<>());
        RunContext run = RunContext.create(
                false, Map.of(), (level, logger, msg) -> captured.add(level + "|" + logger + "|" + msg));

        ExplorerContext.runWith(run, () -> {
            ExplorerLogBridge.emit("INFO", "com.example.Step", "plain message");
            ExplorerLogBridge.emit("WARN\nFAKE", "com.example\rLogger", "line1\r\nforged");
        });

        assertEquals(
                List.of(
                        "INFO|com.example.Step|plain message",
                        "WARN FAKE|com.example Logger|line1  forged"),
                captured);
    }

    @Test
    void isolatesConcurrentRunsWithZeroCrossTalk() throws Exception {
        List<String> logsA = Collections.synchronizedList(new ArrayList<>());
        List<String> logsB = Collections.synchronizedList(new ArrayList<>());
        RunContext runA = RunContext.create(false, Map.of(), (l, lg, m) -> logsA.add(m));
        RunContext runB = RunContext.create(false, Map.of(), (l, lg, m) -> logsB.add(m));
        CountDownLatch entered = new CountDownLatch(2);

        try (ExecutorService vexec = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?> fa = vexec.submit(() -> ExplorerContext.runWith(runA, () -> {
                entered.countDown();
                await(entered);
                ExplorerLogBridge.emit("INFO", "loggerA", "msg-A");
            }));
            Future<?> fb = vexec.submit(() -> ExplorerContext.runWith(runB, () -> {
                entered.countDown();
                await(entered);
                ExplorerLogBridge.emit("INFO", "loggerB", "msg-B");
            }));
            fa.get(5, TimeUnit.SECONDS);
            fb.get(5, TimeUnit.SECONDS);
        }

        assertEquals(List.of("msg-A"), logsA);
        assertEquals(List.of("msg-B"), logsB);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting for concurrent runs");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
