package ar.com.martinrevert.movienotifier.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.AppenderBase;

import java.time.Instant;

/**
 * Lightweight programmatic Logback appender living outside {@code ch.qos.logback} so it stays
 * compatible with GraalVM {@code --initialize-at-build-time=org.slf4j,ch.qos.logback}.
 */
public class InMemoryLogAppender extends AppenderBase<ILoggingEvent> {

    private static final int MAX_MESSAGE_LENGTH = 1000;
    private final LogBufferService logBufferService;

    public InMemoryLogAppender(LogBufferService logBufferService) {
        this.logBufferService = logBufferService;
        setName("IN_MEMORY_LOG_BUFFER");
    }

    @Override
    protected void append(ILoggingEvent eventObject) {
        if (eventObject == null || logBufferService == null) {
            return;
        }

        String formatted = eventObject.getFormattedMessage();
        IThrowableProxy throwable = eventObject.getThrowableProxy();
        if (throwable != null) {
            String exPart = throwable.getClassName() + (throwable.getMessage() != null ? ": " + throwable.getMessage() : "");
            formatted = (formatted == null || formatted.isBlank()) ? exPart : formatted + " | " + exPart;
        }

        if (formatted != null && formatted.length() > MAX_MESSAGE_LENGTH) {
            formatted = formatted.substring(0, MAX_MESSAGE_LENGTH) + "...";
        }

        logBufferService.append(
            Instant.ofEpochMilli(eventObject.getTimeStamp()),
            eventObject.getLevel() != null ? eventObject.getLevel().levelStr : "INFO",
            abbreviateLogger(eventObject.getLoggerName()),
            eventObject.getThreadName(),
            formatted
        );
    }

    static String abbreviateLogger(String loggerName) {
        if (loggerName == null || loggerName.isBlank()) {
            return "";
        }
        int lastDot = loggerName.lastIndexOf('.');
        if (lastDot < 0 || lastDot == loggerName.length() - 1) {
            return loggerName;
        }
        return loggerName.substring(lastDot + 1);
    }
}
