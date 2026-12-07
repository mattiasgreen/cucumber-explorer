package explorer.shell.ports;

import explorer.api.RunContext;
import explorer.core.catalog.BuiltSlice;
import explorer.core.run.RunEvent;
import explorer.core.run.RunExecutionOutcome;
import java.util.List;
import java.util.function.Consumer;

/**
 * Narrow driven port executing an in-memory synthesized {@link BuiltSlice} and streaming
 * immutable {@link RunEvent}s to {@code eventSink}.
 */
@FunctionalInterface
public interface CucumberRunnerPort {

    RunExecutionOutcome execute(
            String runId,
            BuiltSlice slice,
            RunContext runContext,
            List<String> gluePaths,
            Consumer<RunEvent> eventSink);
}
