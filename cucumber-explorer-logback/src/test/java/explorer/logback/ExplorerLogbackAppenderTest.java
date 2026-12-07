package explorer.logback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import explorer.api.ExplorerContext;
import explorer.api.RunContext;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ExplorerLogbackAppenderTest {

    @Test
    void inactiveRunIsNoOp() {
        LoggerContext ctx = new LoggerContext();
        ExplorerLogbackAppender appender = new ExplorerLogbackAppender();
        appender.setContext(ctx);
        appender.start();

        Logger logger = ctx.getLogger("demo.inactive");
        logger.setLevel(Level.DEBUG);
        logger.addAppender(appender);

        assertFalse(ExplorerContext.current().isActive());
        logger.info("should not fail or emit anywhere");
        appender.stop();
    }

    @Test
    void sanitizesCrlfAndRoutesFormattedMessages() {
        LoggerContext ctx = new LoggerContext();
        ExplorerLogbackAppender appender = new ExplorerLogbackAppender();
        appender.setContext(ctx);
        appender.start();

        Logger logger = ctx.getLogger("demo.service");
        logger.setLevel(Level.DEBUG);
        logger.addAppender(appender);

        List<String> captured = new CopyOnWriteArrayList<>();
        RunContext run = RunContext.create(
                false, Map.of(), (level, name, msg) -> captured.add(level + "|" + name + "|" + msg));

        ExplorerContext.runWith(run, () -> logger.warn("line1\r\nline2 for {}", "alice"));

        assertEquals(1, captured.size());
        assertEquals("WARN|demo.service|line1  line2 for alice", captured.get(0));
        appender.stop();
    }

    @Test
    void concurrentRunsReceiveOnlyTheirOwnSlf4jLogs() throws Exception {
        LoggerContext ctx = new LoggerContext();
        ExplorerLogbackAppender appender = new ExplorerLogbackAppender();
        appender.setContext(ctx);
        appender.start();

        Logger logger = ctx.getLogger("demo.concurrent");
        logger.setLevel(Level.DEBUG);
        logger.addAppender(appender);

        List<String> logsA = new CopyOnWriteArrayList<>();
        List<String> logsB = new CopyOnWriteArrayList<>();
        RunContext runA = RunContext.create(false, Map.of(), (l, n, m) -> logsA.add(m));
        RunContext runB = RunContext.create(false, Map.of(), (l, n, m) -> logsB.add(m));

        CountDownLatch bothEntered = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);

        Thread tA = Thread.ofVirtual().start(() -> ExplorerContext.runWith(runA, () -> {
            logger.info("run-A-start");
            bothEntered.countDown();
            await(release);
            logger.info("run-A-end");
        }));

        Thread tB = Thread.ofVirtual().start(() -> ExplorerContext.runWith(runB, () -> {
            logger.info("run-B-start");
            bothEntered.countDown();
            await(release);
            logger.info("run-B-end");
        }));

        assertTrue(bothEntered.await(5, TimeUnit.SECONDS));
        release.countDown();
        tA.join(5000);
        tB.join(5000);

        assertEquals(List.of("run-A-start", "run-A-end"), logsA);
        assertEquals(List.of("run-B-start", "run-B-end"), logsB);
        appender.stop();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
