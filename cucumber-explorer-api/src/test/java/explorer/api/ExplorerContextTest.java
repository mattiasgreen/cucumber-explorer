package explorer.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ExplorerContextTest {

    @Test
    void returnsSafeCiDefaultsWhenInactiveAndNeverReadsSystemProperties() {
        String propKey = "explorer.test.hiddenProp";
        System.setProperty(propKey, "should-not-be-read");
        try {
            RunContext ctx = ExplorerContext.current();
            assertFalse(ctx.isActive());
            assertTrue(ctx.isTeardownEnabled());
            assertEquals(Optional.empty(), ctx.stringParam(propKey));
            assertEquals("fallback", ctx.stringParam(propKey, "fallback"));
            assertEquals(Optional.empty(), ctx.booleanParam(propKey));
            assertTrue(ctx.booleanParam(propKey, true));
            assertFalse(ctx.booleanParam(propKey, false));
            assertEquals(List.of(), ctx.listParam(propKey));
            assertEquals(List.of("a", "b"), ctx.listParam(propKey, List.of("a", "b")));
            assertEquals(Optional.empty(), ctx.secretParam(propKey));
            assertEquals(Map.of(), ctx.paramsWithPrefix("explorer."));

            ctx.record("Order ID", "ORD-1");
            ctx.recordLink("Admin", "https://example.invalid/ord-1");
            ctx.log("ignored in CI");
            assertEquals(List.of(), ctx.artifacts());
        } finally {
            System.clearProperty(propKey);
        }
    }

    @Test
    void exposesTypedParametersAndExcludesSecretsFromPrefixAndStringLookups() {
        Map<String, Object> params = new HashMap<>();
        params.put("env", "staging");
        params.put("dryRun", true);
        params.put("boolString", "false");
        params.put("regions", List.of("eu-west-1", "us-east-1"));
        params.put("api.token", new Secret<>("super-secret-value"));
        params.put("wiremock.delayMs", "250");
        params.put("wiremock.fault", true);
        params.put("wiremock.secretKey", new Secret<>("hidden-wiremock-secret"));

        List<String> logs = Collections.synchronizedList(new ArrayList<>());
        RunContext run = RunContext.create(false, params, logs::add);

        ExplorerContext.runWith(run, () -> {
            RunContext current = ExplorerContext.current();
            assertTrue(current.isActive());
            assertFalse(current.isTeardownEnabled());
            assertEquals(Optional.of("staging"), current.stringParam("env"));
            assertEquals("staging", current.stringParam("env", "default"));
            assertEquals("default", current.stringParam("missing", "default"));

            assertEquals(Optional.of(true), current.booleanParam("dryRun"));
            assertEquals(Optional.of(false), current.booleanParam("boolString"));
            assertTrue(current.booleanParam("dryRun", false));
            assertTrue(current.booleanParam("missingBool", true));

            assertEquals(List.of("eu-west-1", "us-east-1"), current.listParam("regions"));
            assertEquals(List.of("fallback"), current.listParam("missingList", List.of("fallback")));

            assertEquals(Optional.empty(), current.stringParam("api.token"));
            assertEquals(
                    Optional.of(new Secret<>("super-secret-value")), current.secretParam("api.token"));
            assertEquals("[REDACTED]", current.secretParam("api.token").orElseThrow().toString());

            Map<String, String> wiremock = current.paramsWithPrefix("wiremock.");
            assertEquals(Map.of("delayMs", "250", "fault", "true"), wiremock);
            assertFalse(wiremock.containsKey("secretKey"));

            current.record("Customer", "CUST-42");
            current.recordLink("Portal", "https://example.invalid/cust-42");
            current.log("line1\r\nline2");
        });

        assertEquals(
                List.of(
                        new Artifact.Value("Customer", "CUST-42"),
                        new Artifact.Link("Portal", "https://example.invalid/cust-42")),
                run.artifacts());
        assertEquals(List.of("line1  line2"), logs);
        assertFalse(ExplorerContext.current().isActive());
    }

    @Test
    void propagatesAutomaticallyToChildVirtualThreads() throws Exception {
        RunContext run = RunContext.create(false, Map.of("tenant", "acme"), msg -> {});
        AtomicReference<String> directVirtualTenant = new AtomicReference<>();
        AtomicReference<String> executorVirtualTenant = new AtomicReference<>();

        ExplorerContext.runWith(run, () -> {
            Thread child = Thread.ofVirtual().start(() -> {
                directVirtualTenant.set(ExplorerContext.current().stringParam("tenant", "none"));
                ExplorerContext.current().record("DirectVirtual", "ok");
            });
            try {
                child.join(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }

            try (ExecutorService vexec = Executors.newVirtualThreadPerTaskExecutor()) {
                Future<String> future = vexec.submit(() -> {
                    ExplorerContext.current().record("ExecutorVirtual", "ok");
                    return ExplorerContext.current().stringParam("tenant", "none");
                });
                executorVirtualTenant.set(future.get(5, TimeUnit.SECONDS));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });

        assertEquals("acme", directVirtualTenant.get());
        assertEquals("acme", executorVirtualTenant.get());
        assertEquals(2, run.artifacts().size());
        assertFalse(ExplorerContext.current().isActive());
    }

    @Test
    void wrapPropagatesToSharedPlatformThreadPoolAndCleansUpWorkerThread() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(1);
        try {
            // Warm up the single worker thread BEFORE any RunContext is active so it does not inherit anything.
            assertFalse(pool.submit(() -> ExplorerContext.current().isActive()).get(5, TimeUnit.SECONDS));

            RunContext run = RunContext.create(false, Map.of("correlationId", "corr-99"), msg -> {});
            String callableResult = ExplorerContext.callWith(run, () -> {
                RunContext captured = ExplorerContext.current();
                pool.submit(captured.wrap(() -> {
                            assertTrue(ExplorerContext.current().isActive());
                            ExplorerContext.current().record("PooledRunnable", "done");
                        }))
                        .get(5, TimeUnit.SECONDS);

                return pool.submit(captured.wrap(() -> {
                            ExplorerContext.current().record("PooledCallable", "done");
                            return ExplorerContext.current().stringParam("correlationId", "missing");
                        }))
                        .get(5, TimeUnit.SECONDS);
            });

            assertEquals("corr-99", callableResult);
            assertEquals(2, run.artifacts().size());
            // Verify worker thread has zero ThreadLocal leak after wrapped tasks finish.
            assertFalse(pool.submit(() -> ExplorerContext.current().isActive()).get(5, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void recordsArtifactsAndLogsSafelyUnderConcurrentVirtualThreads() throws Exception {
        int workerCount = 32;
        List<String> logs = Collections.synchronizedList(new ArrayList<>());
        RunContext run = RunContext.create(false, Map.of(), logs::add);
        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);

        ExplorerContext.runWith(run, () -> {
            try (ExecutorService vexec = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < workerCount; i++) {
                    int idx = i;
                    futures.add(vexec.submit(() -> {
                        ready.countDown();
                        try {
                            assertTrue(start.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(e);
                        }
                        ExplorerContext.current().record("Item-" + idx, "val-" + idx);
                        ExplorerContext.current().recordLink("Link-" + idx, "https://example.invalid/" + idx);
                        ExplorerContext.current().log("log-" + idx);
                    }));
                }
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                start.countDown();
                for (Future<?> f : futures) {
                    f.get(5, TimeUnit.SECONDS);
                }
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });

        assertEquals(workerCount * 2, run.artifacts().size());
        assertEquals(workerCount, logs.size());
    }

    @Test
    void cleansUpDeterministicallyOnExceptionAndRestoresNestedContextsWithoutCrossTalk() throws Exception {
        RunContext outer = RunContext.create(false, Map.of("scope", "outer"), msg -> {});
        RunContext inner = RunContext.create(true, Map.of("scope", "inner"), msg -> {});

        assertThrows(
                IllegalStateException.class,
                () -> ExplorerContext.runWith(outer, () -> {
                    assertEquals("outer", ExplorerContext.current().stringParam("scope", ""));
                    ExplorerContext.runWith(inner, () -> {
                        assertEquals("inner", ExplorerContext.current().stringParam("scope", ""));
                        assertTrue(ExplorerContext.current().isTeardownEnabled());
                    });
                    assertEquals("outer", ExplorerContext.current().stringParam("scope", ""));
                    assertFalse(ExplorerContext.current().isTeardownEnabled());
                    throw new IllegalStateException("boom");
                }));

        assertFalse(ExplorerContext.current().isActive());
        assertTrue(ExplorerContext.current().isTeardownEnabled());

        // Concurrent runs on separate virtual threads must not leak into each other.
        RunContext runA = RunContext.create(false, Map.of("id", "A"), msg -> {});
        RunContext runB = RunContext.create(false, Map.of("id", "B"), msg -> {});
        CountDownLatch bothEntered = new CountDownLatch(2);
        try (ExecutorService vexec = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<String> fa = vexec.submit(() -> ExplorerContext.callWith(runA, () -> {
                bothEntered.countDown();
                assertTrue(bothEntered.await(5, TimeUnit.SECONDS));
                return ExplorerContext.current().stringParam("id", "");
            }));
            Future<String> fb = vexec.submit(() -> ExplorerContext.callWith(runB, () -> {
                bothEntered.countDown();
                assertTrue(bothEntered.await(5, TimeUnit.SECONDS));
                return ExplorerContext.current().stringParam("id", "");
            }));
            assertEquals("A", fa.get(5, TimeUnit.SECONDS));
            assertEquals("B", fb.get(5, TimeUnit.SECONDS));
        }
    }
}
