package explorer.logback;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import explorer.api.ExplorerContext;
import explorer.api.ExplorerLogBridge;

/**
 * Optional Logback appender routing SLF4J log events strictly to the active Run's
 * {@link ExplorerLogBridge} with zero overhead when no Run is active and zero cross-talk
 * between concurrent Runs.
 */
public final class ExplorerLogbackAppender extends AppenderBase<ILoggingEvent> {

    @Override
    protected void append(ILoggingEvent eventObject) {
        if (!ExplorerContext.current().isActive()) {
            return;
        }
        Level levelObj = eventObject.getLevel();
        String level = levelObj != null ? levelObj.toString() : "INFO";
        String loggerName = eventObject.getLoggerName();
        String logger = loggerName != null ? loggerName : "";
        String formatted = eventObject.getFormattedMessage();
        String message = formatted != null ? formatted : "";
        ExplorerLogBridge.emit(level, logger, message);
    }
}
