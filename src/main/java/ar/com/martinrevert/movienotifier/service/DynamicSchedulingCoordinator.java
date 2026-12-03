package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.logging.LogBufferService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Coordinates dynamic fixed-delay scheduling for movie polling, metadata backfill, and daily
 * retention cleanup, propagating live {@link RuntimeConfigService} updates immediately without
 * requiring a restart.
 */
@Component
public class DynamicSchedulingCoordinator {

    private static final Logger logger = LoggerFactory.getLogger(DynamicSchedulingCoordinator.class);

    private final TaskScheduler taskScheduler;
    private final RuntimeConfigService runtimeConfigService;
    private final MoviePollingService moviePollingService;
    private final MovieMetadataBackfillService movieMetadataBackfillService;
    private final MovieCleanupService movieCleanupService;
    private final LogBufferService logBufferService;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean pollingExecuting = new AtomicBoolean(false);
    private final AtomicBoolean backfillExecuting = new AtomicBoolean(false);
    private final AtomicBoolean cleanupExecuting = new AtomicBoolean(false);
    private final ReentrantLock pollingLock = new ReentrantLock();
    private final ReentrantLock backfillLock = new ReentrantLock();
    private final ReentrantLock cleanupLock = new ReentrantLock();

    private ScheduledFuture<?> pollingFuture;
    private ScheduledFuture<?> backfillFuture;
    private ScheduledFuture<?> cleanupFuture;
    private boolean pollingPendingImmediate;
    private boolean backfillPendingImmediate;
    private boolean cleanupPendingImmediate;

    public DynamicSchedulingCoordinator(
        TaskScheduler taskScheduler,
        RuntimeConfigService runtimeConfigService,
        MoviePollingService moviePollingService,
        MovieMetadataBackfillService movieMetadataBackfillService,
        MovieCleanupService movieCleanupService,
        LogBufferService logBufferService
    ) {
        this.taskScheduler = taskScheduler;
        this.runtimeConfigService = runtimeConfigService;
        this.moviePollingService = moviePollingService;
        this.movieMetadataBackfillService = movieMetadataBackfillService;
        this.movieCleanupService = movieCleanupService;
        this.logBufferService = logBufferService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!running.compareAndSet(false, true)) {
            return;
        }

        // Apply any persisted log buffer limits loaded from DB on startup.
        logBufferService.updateLimits(
            runtimeConfigService.getLogsBufferSize(),
            runtimeConfigService.getLogsMaxSseClients(),
            runtimeConfigService.getLogsSseHeartbeatMs()
        );

        runtimeConfigService.addChangeListener(this::onConfigChanged);

        schedulePolling(0L);
        scheduleBackfill(runtimeConfigService.getBackfillInitialDelayMs());
        scheduleCleanup(runtimeConfigService.getCleanupInitialDelayMs());
    }

    /**
     * Resets backfill completion state and triggers an immediate scan, queuing an immediate
     * rerun if a backfill cycle is currently in progress.
     */
    public void triggerBackfillNow() {
        movieMetadataBackfillService.resetCompleted();
        if (running.get()) {
            scheduleBackfill(0L);
        }
    }

    /**
     * Executes expired-movie cleanup immediately on demand and resets the next scheduled delay.
     *
     * @return number of deleted rows (0 if a cleanup cycle is already executing)
     */
    public int runCleanupNow() {
        cleanupLock.lock();
        try {
            if (cleanupExecuting.get()) {
                if (running.get()) {
                    cleanupPendingImmediate = true;
                }
                return 0;
            }
            cleanupExecuting.set(true);
            cleanupPendingImmediate = false;
            cancelQuietly(cleanupFuture);
        } finally {
            cleanupLock.unlock();
        }

        try {
            return movieCleanupService.cleanupExpiredMovies(true);
        } finally {
            cleanupLock.lock();
            try {
                cleanupExecuting.set(false);
                boolean immediate = cleanupPendingImmediate;
                cleanupPendingImmediate = false;
                if (running.get()) {
                    scheduleCleanup(immediate ? 0L : runtimeConfigService.getCleanupIntervalMs());
                }
            } finally {
                cleanupLock.unlock();
            }
        }
    }

    @PreDestroy
    void shutdown() {
        running.set(false);
        pollingLock.lock();
        try {
            cancelQuietly(pollingFuture);
            pollingFuture = null;
        } finally {
            pollingLock.unlock();
        }
        backfillLock.lock();
        try {
            cancelQuietly(backfillFuture);
            backfillFuture = null;
        } finally {
            backfillLock.unlock();
        }
        cleanupLock.lock();
        try {
            cancelQuietly(cleanupFuture);
            cleanupFuture = null;
        } finally {
            cleanupLock.unlock();
        }
    }

    private void onConfigChanged(RuntimeConfigService.ConfigChangeEvent event) {
        RuntimeConfigService.ConfigSnapshot prev = event.previous();
        RuntimeConfigService.ConfigSnapshot curr = event.current();

        if (prev.logsBufferSize() != curr.logsBufferSize()
            || prev.logsMaxSseClients() != curr.logsMaxSseClients()
            || prev.logsSseHeartbeatMs() != curr.logsSseHeartbeatMs()) {
            logBufferService.updateLimits(
                curr.logsBufferSize(),
                curr.logsMaxSseClients(),
                curr.logsSseHeartbeatMs()
            );
        }

        if (running.get()) {
            boolean pollingReEnabled = !prev.pollingEnabled() && curr.pollingEnabled();
            boolean pollingIntervalChanged = prev.pollingIntervalMs() != curr.pollingIntervalMs();
            if (pollingReEnabled || pollingIntervalChanged) {
                long delay = pollingReEnabled ? 0L : curr.pollingIntervalMs();
                logger.info("Rescheduling movie polling with delay {}ms (enabled={}).", delay, curr.pollingEnabled());
                schedulePolling(delay);
            }

            boolean backfillReEnabled = !prev.backfillEnabled() && curr.backfillEnabled();
            boolean backfillIntervalChanged = prev.backfillIntervalMs() != curr.backfillIntervalMs();
            if (backfillReEnabled) {
                movieMetadataBackfillService.resetCompleted();
            }
            if (backfillReEnabled || backfillIntervalChanged) {
                long delay = backfillReEnabled ? 0L : curr.backfillIntervalMs();
                logger.info("Rescheduling metadata backfill with delay {}ms (enabled={}).", delay, curr.backfillEnabled());
                scheduleBackfill(delay);
            }

            boolean cleanupReEnabled = !prev.cleanupEnabled() && curr.cleanupEnabled();
            boolean cleanupIntervalChanged = prev.cleanupIntervalMs() != curr.cleanupIntervalMs();
            if (cleanupReEnabled || cleanupIntervalChanged) {
                long delay = cleanupReEnabled ? 0L : curr.cleanupIntervalMs();
                logger.info("Rescheduling movie retention cleanup with delay {}ms (enabled={}).", delay, curr.cleanupEnabled());
                scheduleCleanup(delay);
            }
        }
    }

    private void schedulePolling(long delayMs) {
        pollingLock.lock();
        try {
            if (pollingExecuting.get()) {
                if (delayMs == 0L) {
                    pollingPendingImmediate = true;
                }
                return;
            }
            cancelQuietly(pollingFuture);
            if (!running.get()) {
                return;
            }
            pollingFuture = taskScheduler.schedule(
                this::runPollingAndReschedule,
                Instant.now().plusMillis(Math.max(0L, delayMs))
            );
        } finally {
            pollingLock.unlock();
        }
    }

    private void runPollingAndReschedule() {
        pollingLock.lock();
        try {
            if (!running.get() || pollingExecuting.get()) {
                return;
            }
            pollingExecuting.set(true);
            pollingPendingImmediate = false;
        } finally {
            pollingLock.unlock();
        }

        try {
            moviePollingService.pollMovies();
        } catch (RuntimeException ex) {
            logger.error("Error while running scheduled movie polling", ex);
        } finally {
            pollingLock.lock();
            try {
                pollingExecuting.set(false);
                boolean immediate = pollingPendingImmediate;
                pollingPendingImmediate = false;
                if (running.get()) {
                    schedulePolling(immediate ? 0L : runtimeConfigService.getPollingIntervalMs());
                }
            } finally {
                pollingLock.unlock();
            }
        }
    }

    private void scheduleBackfill(long delayMs) {
        backfillLock.lock();
        try {
            if (backfillExecuting.get()) {
                if (delayMs == 0L) {
                    backfillPendingImmediate = true;
                }
                return;
            }
            cancelQuietly(backfillFuture);
            if (!running.get()) {
                return;
            }
            backfillFuture = taskScheduler.schedule(
                this::runBackfillAndReschedule,
                Instant.now().plusMillis(Math.max(0L, delayMs))
            );
        } finally {
            backfillLock.unlock();
        }
    }

    private void runBackfillAndReschedule() {
        backfillLock.lock();
        try {
            if (!running.get() || backfillExecuting.get()) {
                return;
            }
            backfillExecuting.set(true);
            backfillPendingImmediate = false;
        } finally {
            backfillLock.unlock();
        }

        try {
            movieMetadataBackfillService.backfillBatch();
        } catch (RuntimeException ex) {
            logger.error("Error while running scheduled metadata backfill", ex);
        } finally {
            backfillLock.lock();
            try {
                backfillExecuting.set(false);
                boolean immediate = backfillPendingImmediate;
                backfillPendingImmediate = false;
                if (running.get()) {
                    scheduleBackfill(immediate ? 0L : runtimeConfigService.getBackfillIntervalMs());
                }
            } finally {
                backfillLock.unlock();
            }
        }
    }

    private void scheduleCleanup(long delayMs) {
        cleanupLock.lock();
        try {
            if (cleanupExecuting.get()) {
                if (delayMs == 0L) {
                    cleanupPendingImmediate = true;
                }
                return;
            }
            cancelQuietly(cleanupFuture);
            if (!running.get()) {
                return;
            }
            cleanupFuture = taskScheduler.schedule(
                this::runCleanupAndReschedule,
                Instant.now().plusMillis(Math.max(0L, delayMs))
            );
        } finally {
            cleanupLock.unlock();
        }
    }

    private void runCleanupAndReschedule() {
        cleanupLock.lock();
        try {
            if (!running.get() || cleanupExecuting.get()) {
                return;
            }
            cleanupExecuting.set(true);
            cleanupPendingImmediate = false;
        } finally {
            cleanupLock.unlock();
        }

        try {
            movieCleanupService.cleanupExpiredMovies();
        } catch (RuntimeException ex) {
            logger.error("Error while running scheduled movie retention cleanup", ex);
        } finally {
            cleanupLock.lock();
            try {
                cleanupExecuting.set(false);
                boolean immediate = cleanupPendingImmediate;
                cleanupPendingImmediate = false;
                if (running.get()) {
                    scheduleCleanup(immediate ? 0L : runtimeConfigService.getCleanupIntervalMs());
                }
            } finally {
                cleanupLock.unlock();
            }
        }
    }

    private static void cancelQuietly(ScheduledFuture<?> future) {
        if (future != null && !future.isDone()) {
            future.cancel(false);
        }
    }
}
