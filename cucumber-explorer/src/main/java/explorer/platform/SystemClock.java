package explorer.platform;

import explorer.shell.ports.ClockPort;
import java.time.Instant;

/**
 * Production {@link ClockPort} backed by the system wall clock.
 */
public final class SystemClock implements ClockPort {

    @Override
    public Instant now() {
        return Instant.now();
    }
}
