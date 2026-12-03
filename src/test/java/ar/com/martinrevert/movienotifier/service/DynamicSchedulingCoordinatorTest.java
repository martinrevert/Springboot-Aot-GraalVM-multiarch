package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.logging.LogBufferService;
import ar.com.martinrevert.movienotifier.repository.AppSettingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.TaskScheduler;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Delayed;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DynamicSchedulingCoordinatorTest {

    @Mock
    private AppSettingRepository appSettingRepository;

    @Mock
    private MoviePollingService moviePollingService;

    @Mock
    private MovieMetadataBackfillService movieMetadataBackfillService;

    @Mock
    private MovieCleanupService movieCleanupService;

    @Mock
    private LogBufferService logBufferService;

    private RuntimeConfigService runtimeConfigService;
    private RecordingTaskScheduler scheduler;
    private DynamicSchedulingCoordinator coordinator;

    @BeforeEach
    void setUp() {
        when(appSettingRepository.findAll()).thenReturn(List.of());
        runtimeConfigService = new RuntimeConfigService(
            appSettingRepository,
            6.5,
            Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC)
        );
        scheduler = new RecordingTaskScheduler();
        coordinator = new DynamicSchedulingCoordinator(
            scheduler,
            runtimeConfigService,
            moviePollingService,
            movieMetadataBackfillService,
            movieCleanupService,
            logBufferService
        );
    }

    @Test
    void onApplicationReadyAppliesLogLimitsAndSchedulesAllTasks() {
        coordinator.onApplicationReady();

        verify(logBufferService).updateLimits(400, 10, 20_000L);
        assertEquals(3, scheduler.tasks.size());
    }

    @Test
    void configChangeReschedulesTasksAndPropagatesLogLimitsImmediately() {
        coordinator.onApplicationReady();
        int initialCount = scheduler.tasks.size();

        runtimeConfigService.updateAppConfig(
            new ar.com.martinrevert.movienotifier.dto.UpdateAppConfigRequest(
                null, null, null, null, 120_000L, null,
                null, null, 45_000L,
                null, null, 43_200_000L,
                600, 15, 10_000L
            ),
            false
        );

        verify(logBufferService).updateLimits(600, 15, 10_000L);
        assertEquals(initialCount + 3, scheduler.tasks.size());
        assertTrue(scheduler.tasks.get(0).cancelled);
        assertTrue(scheduler.tasks.get(1).cancelled);
        assertTrue(scheduler.tasks.get(2).cancelled);
    }

    @Test
    void triggerBackfillNowQueuesImmediateRerunWhenBackfillIsCurrentlyExecuting() throws Exception {
        coordinator.onApplicationReady();
        ScheduledTask backfillTask = scheduler.tasks.get(1);

        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger batchCalls = new AtomicInteger(0);

        doAnswer(_ -> {
            if (batchCalls.incrementAndGet() == 1) {
                started.countDown();
                assertTrue(release.await(5, TimeUnit.SECONDS));
            }
            return null;
        }).when(movieMetadataBackfillService).backfillBatch();

        Thread worker = new Thread(backfillTask.runnable);
        worker.start();
        assertTrue(started.await(5, TimeUnit.SECONDS));

        coordinator.triggerBackfillNow();
        verify(movieMetadataBackfillService).resetCompleted();

        release.countDown();
        worker.join(5000);

        // Next scheduled backfill should have been scheduled with 0ms delay (now or earlier than normal 30s)
        ScheduledTask rescheduled = scheduler.tasks.getLast();
        assertFalse(rescheduled.cancelled);
        assertTrue(rescheduled.startTime.isBefore(Instant.now().plusSeconds(5)));
    }

    @Test
    void runCleanupNowSkipsConcurrentExecutionAndQueuesImmediateFollowUp() throws Exception {
        coordinator.onApplicationReady();
        ScheduledTask cleanupTask = scheduler.tasks.get(2);

        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(movieCleanupService.cleanupExpiredMovies()).thenAnswer(_ -> {
            started.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return 3;
        });

        Thread worker = new Thread(cleanupTask.runnable);
        worker.start();
        assertTrue(started.await(5, TimeUnit.SECONDS));

        int concurrentResult = coordinator.runCleanupNow();
        assertEquals(0, concurrentResult);
        verify(movieCleanupService, never()).cleanupExpiredMovies(true);

        release.countDown();
        worker.join(5000);

        ScheduledTask rescheduled = scheduler.tasks.getLast();
        assertTrue(rescheduled.startTime.isBefore(Instant.now().plusSeconds(5)));
    }

    @Test
    void scheduledTasksSurviveRuntimeExceptionsAndRescheduleCleanly() {
        coordinator.onApplicationReady();
        ScheduledTask pollingTask = scheduler.tasks.get(0);
        ScheduledTask backfillTask = scheduler.tasks.get(1);

        doThrow(new RuntimeException("YTS error")).when(moviePollingService).pollMovies();
        doThrow(new RuntimeException("DB error")).when(movieMetadataBackfillService).backfillBatch();

        pollingTask.runnable.run();
        backfillTask.runnable.run();

        // Both tasks still rescheduled instead of terminating the scheduling loop
        assertEquals(5, scheduler.tasks.size());
    }

    @Test
    void shutdownCancelsAllPendingFutures() {
        coordinator.onApplicationReady();
        coordinator.shutdown();

        assertEquals(3, scheduler.tasks.size());
        assertTrue(scheduler.tasks.stream().allMatch(t -> t.cancelled));
    }

    private static final class RecordingTaskScheduler implements TaskScheduler {
        final List<ScheduledTask> tasks = new CopyOnWriteArrayList<>();

        @Override
        public ScheduledFuture<?> schedule(Runnable task, org.springframework.scheduling.Trigger trigger) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable task, Instant startTime) {
            ScheduledTask recorded = new ScheduledTask(task, startTime);
            tasks.add(recorded);
            return recorded;
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, Instant startTime, java.time.Duration period) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, java.time.Duration period) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, Instant startTime, java.time.Duration delay) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, java.time.Duration delay) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class ScheduledTask implements ScheduledFuture<Object> {
        final Runnable runnable;
        final Instant startTime;
        volatile boolean cancelled;

        ScheduledTask(Runnable runnable, Instant startTime) {
            this.runnable = runnable;
            this.startTime = startTime;
        }

        @Override
        public long getDelay(TimeUnit unit) {
            return 0;
        }

        @Override
        public int compareTo(Delayed o) {
            return 0;
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            cancelled = true;
            return true;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public boolean isDone() {
            return cancelled;
        }

        @Override
        public Object get() {
            return null;
        }

        @Override
        public Object get(long timeout, TimeUnit unit) {
            return null;
        }
    }
}
