package explorer.shell.ports;

import java.time.Instant;

/**
 * Narrow driven port supplying wall-clock timestamps so {@code core/} and {@code shell/}
 * never call ambient {@code Instant.now()}.
 */
@FunctionalInterface
public interface ClockPort {

    Instant now();
}
