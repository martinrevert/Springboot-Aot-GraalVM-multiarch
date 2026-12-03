package ar.com.martinrevert.movienotifier.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LogAppenderRegistrar {

    private final LogBufferService logBufferService;
    private InMemoryLogAppender appender;

    public LogAppenderRegistrar(LogBufferService logBufferService) {
        this.logBufferService = logBufferService;
    }

    @PostConstruct
    void attach() {
        ILoggerFactory factory = LoggerFactory.getILoggerFactory();
        if (!(factory instanceof LoggerContext context)) {
            return;
        }
        Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        if (root.getAppender("IN_MEMORY_LOG_BUFFER") != null) {
            return;
        }
        InMemoryLogAppender instance = new InMemoryLogAppender(logBufferService);
        instance.setContext(context);
        instance.start();
        root.addAppender(instance);
        this.appender = instance;
    }

    @PreDestroy
    void detach() {
        if (appender == null) {
            return;
        }
        ILoggerFactory factory = LoggerFactory.getILoggerFactory();
        if (factory instanceof LoggerContext context) {
            Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
            root.detachAppender(appender);
        }
        appender.stop();
        appender = null;
    }
}
