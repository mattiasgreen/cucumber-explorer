package explorer.platform;

import explorer.api.ExplorerContext;
import explorer.api.RunContext;
import explorer.core.catalog.BuiltSlice;
import explorer.core.run.RunEvent;
import explorer.core.run.RunExecutionOutcome;
import explorer.core.run.StepStatus;
import explorer.shell.ports.ClockPort;
import explorer.shell.ports.CucumberRunnerPort;
import io.cucumber.core.feature.FeatureParser;
import io.cucumber.core.feature.GluePath;
import io.cucumber.core.gherkin.Feature;
import io.cucumber.core.options.RuntimeOptions;
import io.cucumber.core.options.RuntimeOptionsBuilder;
import io.cucumber.core.resource.Resource;
import io.cucumber.core.runtime.Runtime;
import io.cucumber.plugin.ConcurrentEventListener;
import io.cucumber.plugin.event.EventPublisher;
import io.cucumber.plugin.event.PickleStepTestStep;
import io.cucumber.plugin.event.Status;
import io.cucumber.plugin.event.TestCaseFinished;
import io.cucumber.plugin.event.TestRunFinished;
import io.cucumber.plugin.event.TestStepFinished;
import io.cucumber.plugin.event.TestStepStarted;
import io.cucumber.plugin.event.WriteEvent;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Narrow {@code platform/} adapter isolating all {@code io.cucumber.core.*} and
 * {@code io.cucumber.plugin.*} usage. Executes an in-memory synthesized {@link BuiltSlice}
 * synchronously on the caller's virtual thread ({@code threads == 1}) with zero disk I/O
 * and streams lifecycle events via a per-Run {@link ConcurrentEventListener} backed by an
 * async queue so {@code SynchronizedEventBus} never pins virtual threads on I/O.
 */
public final class CucumberSliceExecutor implements CucumberRunnerPort {

    private final ClockPort clock;
    private final Supplier<ClassLoader> classLoaderSupplier;

    public CucumberSliceExecutor(ClockPort clock) {
        this(clock, CucumberSliceExecutor::defaultClassLoader);
    }

    public CucumberSliceExecutor(ClockPort clock, Supplier<ClassLoader> classLoaderSupplier) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.classLoaderSupplier = Objects.requireNonNull(classLoaderSupplier, "classLoaderSupplier");
    }

    @Override
    public RunExecutionOutcome execute(
            String runId,
            BuiltSlice slice,
            RunContext runContext,
            List<String> gluePaths,
            Consumer<RunEvent> eventSink) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(slice, "slice");
        Objects.requireNonNull(runContext, "runContext");
        Objects.requireNonNull(gluePaths, "gluePaths");
        Objects.requireNonNull(eventSink, "eventSink");

        BlockingQueue<QueueEntry> queue = new LinkedBlockingQueue<>();
        Thread drainer = startDrainer(runId, queue, eventSink);
        AtomicReference<String> firstError = new AtomicReference<>("");
        ConcurrentEventListener listener = createListener(runId, queue, firstError);

        try {
            return runCucumber(runId, slice, runContext, gluePaths, listener, firstError);
        } finally {
            finishDrainer(queue, drainer);
        }
    }

    private RunExecutionOutcome runCucumber(
            String runId,
            BuiltSlice slice,
            RunContext runContext,
            List<String> gluePaths,
            ConcurrentEventListener listener,
            AtomicReference<String> firstError) {
        try {
            Feature feature = parseInMemoryFeature(runId, slice.gherkinText());
            RuntimeOptions options = buildRuntimeOptions(gluePaths);
            Runtime runtime = Runtime.builder()
                    .withRuntimeOptions(options)
                    .withClassLoader(classLoaderSupplier)
                    .withFeatureSupplier(() -> List.of(feature))
                    .withAdditionalPlugins(listener)
                    .build();

            ExplorerContext.runWith(runContext, runtime::run);
            if (Thread.currentThread().isInterrupted()) {
                return RunExecutionOutcome.cancelledOutcome("Run cancelled");
            }
            if (runtime.exitStatus() == 0) {
                return RunExecutionOutcome.passedOutcome();
            }
            String err = Objects.requireNonNullElse(firstError.get(), "");
            return RunExecutionOutcome.failedOutcome(err.isEmpty() ? "Scenario failed" : err);
        } catch (RuntimeException ex) {
            if (Thread.currentThread().isInterrupted() || hasInterruptedCause(ex)) {
                return RunExecutionOutcome.cancelledOutcome("Run cancelled");
            }
            String err = Objects.requireNonNullElse(firstError.get(), "");
            if (!err.isEmpty()) {
                return RunExecutionOutcome.failedOutcome(err);
            }
            return RunExecutionOutcome.failedOutcome(errorMessageOf(ex));
        }
    }

    private ConcurrentEventListener createListener(
            String runId, BlockingQueue<QueueEntry> queue, AtomicReference<String> firstError) {
        AtomicInteger stepCounter = new AtomicInteger(0);
        return (EventPublisher publisher) -> {
            publisher.registerHandlerFor(TestStepStarted.class, ev -> onStepStarted(runId, ev, stepCounter, queue));
            publisher.registerHandlerFor(
                    TestStepFinished.class, ev -> onStepFinished(runId, ev, stepCounter, queue, firstError));
            publisher.registerHandlerFor(WriteEvent.class, ev -> onWriteEvent(runId, ev, queue));
            publisher.registerHandlerFor(TestCaseFinished.class, ev -> onCaseFinished(ev, firstError));
            publisher.registerHandlerFor(TestRunFinished.class, ev -> onRunFinished(ev, firstError));
        };
    }

    private void onStepStarted(
            String runId, TestStepStarted event, AtomicInteger stepCounter, BlockingQueue<QueueEntry> queue) {
        if (event.getTestStep() instanceof PickleStepTestStep ps) {
            int idx = stepCounter.incrementAndGet();
            queue.add(new QueueEntry.Event(new RunEvent.StepStarted(
                    runId,
                    idx,
                    ps.getStep().getKeyword().trim(),
                    ps.getStep().getText(),
                    clock.now())));
        }
    }

    private void onStepFinished(
            String runId,
            TestStepFinished event,
            AtomicInteger stepCounter,
            BlockingQueue<QueueEntry> queue,
            AtomicReference<String> firstError) {
        Throwable error = event.getResult().getError();
        String message = error != null ? errorMessageOf(error) : "";
        String stackTrace = error != null ? formatStackTrace(error) : "";
        if (!message.isEmpty()) {
            firstError.compareAndSet("", message);
        }
        if (event.getTestStep() instanceof PickleStepTestStep ps) {
            queue.add(new QueueEntry.Event(new RunEvent.StepFinished(
                    runId,
                    stepCounter.get(),
                    ps.getStep().getKeyword().trim(),
                    ps.getStep().getText(),
                    mapStatus(event.getResult().getStatus()),
                    Math.max(0L, event.getResult().getDuration().toMillis()),
                    message,
                    stackTrace,
                    clock.now())));
        }
    }

    private void onWriteEvent(String runId, WriteEvent event, BlockingQueue<QueueEntry> queue) {
        String text = event.getText();
        if (text != null) {
            queue.add(new QueueEntry.Event(
                    new RunEvent.LogLine(runId, "INFO", "cucumber.scenario", text, clock.now())));
        }
    }

    private void onCaseFinished(TestCaseFinished event, AtomicReference<String> firstError) {
        Throwable error = event.getResult().getError();
        if (error != null) {
            firstError.compareAndSet("", errorMessageOf(error));
        }
    }

    private void onRunFinished(TestRunFinished event, AtomicReference<String> firstError) {
        Throwable error = event.getResult().getError();
        if (error != null) {
            firstError.compareAndSet("", errorMessageOf(error));
        }
    }

    private static Feature parseInMemoryFeature(String runId, String gherkinText) {
        byte[] bytes = gherkinText.getBytes(StandardCharsets.UTF_8);
        URI uri = URI.create("memory:///explorer/" + runId + ".feature");
        Resource resource = new Resource() {
            @Override
            public URI getUri() {
                return uri;
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(bytes);
            }
        };
        FeatureParser parser = new FeatureParser(UUID::randomUUID);
        return parser.parseResource(resource)
                .orElseThrow(() -> new IllegalArgumentException("Empty or unparseable sliced feature"));
    }

    private static RuntimeOptions buildRuntimeOptions(List<String> gluePaths) {
        RuntimeOptionsBuilder builder = new RuntimeOptionsBuilder();
        for (String glue : gluePaths) {
            if (!glue.isBlank()) {
                builder.addGlue(GluePath.parse(glue));
            }
        }
        return builder.build();
    }

    private static Thread startDrainer(
            String runId, BlockingQueue<QueueEntry> queue, Consumer<RunEvent> eventSink) {
        return Thread.ofVirtual().name("explorer-events-" + runId).start(() -> {
            try {
                while (true) {
                    QueueEntry entry = queue.take();
                    if (entry instanceof QueueEntry.End) {
                        break;
                    }
                    QueueEntry.Event ev = (QueueEntry.Event) entry;
                    eventSink.accept(ev.event());
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static void finishDrainer(BlockingQueue<QueueEntry> queue, Thread drainer) {
        queue.add(QueueEntry.End.INSTANCE);
        boolean wasInterrupted = Thread.interrupted();
        try {
            drainer.join();
        } catch (InterruptedException ignored) {
            wasInterrupted = true;
        } finally {
            if (wasInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static StepStatus mapStatus(Status status) {
        return switch (status) {
            case PASSED -> StepStatus.PASSED;
            case FAILED -> StepStatus.FAILED;
            case SKIPPED -> StepStatus.SKIPPED;
            case PENDING -> StepStatus.PENDING;
            case UNDEFINED -> StepStatus.UNDEFINED;
            case AMBIGUOUS -> StepStatus.AMBIGUOUS;
            case UNUSED -> StepStatus.SKIPPED;
        };
    }

    private static boolean hasInterruptedCause(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null) {
            if (cursor instanceof InterruptedException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static String errorMessageOf(Throwable error) {
        String message = error.getMessage();
        return (message != null && !message.isBlank()) ? message : error.getClass().getSimpleName();
    }

    private static String formatStackTrace(Throwable error) {
        StringBuilder sb = new StringBuilder(256);
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < 5) {
            if (depth > 0) {
                sb.append("Caused by: ");
            }
            sb.append(current).append('\n');
            for (StackTraceElement frame : current.getStackTrace()) {
                sb.append("\tat ").append(frame).append('\n');
            }
            current = current.getCause();
            depth++;
        }
        return sb.toString();
    }

    private static ClassLoader defaultClassLoader() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return context != null ? context : CucumberSliceExecutor.class.getClassLoader();
    }

    private sealed interface QueueEntry permits QueueEntry.Event, QueueEntry.End {
        record Event(RunEvent event) implements QueueEntry {}

        final class End implements QueueEntry {
            static final End INSTANCE = new End();

            private End() {}
        }
    }
}
