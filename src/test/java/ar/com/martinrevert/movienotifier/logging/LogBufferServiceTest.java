package ar.com.martinrevert.movienotifier.logging;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogBufferServiceTest {

    @Test
    void rotatesOldestEntriesWhenCapacityExceeded() {
        LogBufferService service = new LogBufferService(50);

        for (int i = 1; i <= 75; i++) {
            service.append(Instant.ofEpochSecond(i), "INFO", "MoviePollingService", "vt-1", "Line " + i);
        }

        List<LogEntry> all = service.getRecent(100);
        assertEquals(50, all.size());
        assertEquals(26L, all.getFirst().seq());
        assertEquals("Line 26", all.getFirst().message());
        assertEquals(75L, all.getLast().seq());
        assertEquals("Line 75", all.getLast().message());
    }

    @Test
    void getSinceReturnsOnlyNewerEntries() {
        LogBufferService service = new LogBufferService(50);
        for (int i = 1; i <= 5; i++) {
            service.append(Instant.ofEpochSecond(i), "INFO", "Test", "main", "Msg " + i);
        }

        List<LogEntry> missed = service.getSince(3L);
        assertEquals(2, missed.size());
        assertEquals(4L, missed.get(0).seq());
        assertEquals(5L, missed.get(1).seq());
    }

    @Test
    void getSinceFallsBackToRecentBacklogWhenLastEventIdExceedsCurrentSequence() {
        LogBufferService service = new LogBufferService(50);
        for (int i = 1; i <= 3; i++) {
            service.append(Instant.ofEpochSecond(i), "INFO", "Test", "main", "Fresh " + i);
        }

        // Simulates a browser reconnecting after backend restart with an old Last-Event-ID=500
        List<LogEntry> recovered = service.getSince(500L);
        assertEquals(3, recovered.size());
        assertEquals(1L, recovered.getFirst().seq());
        assertEquals(3L, recovered.getLast().seq());
    }

    @Test
    void resolveLastEventSeqDetectsMismatchedBootIdEvenWhenSequenceCatchesUp() {
        LogBufferService oldProcess = new LogBufferService(50);
        LogBufferService newProcess = new LogBufferService(50);
        for (int i = 1; i <= 50; i++) {
            newProcess.append(Instant.ofEpochSecond(i), "INFO", "Test", "main", "Boot " + i);
        }

        // Legacy plain numeric still resolves for backward compatibility
        assertEquals(10L, newProcess.resolveLastEventSeq("10"));
        // Mismatched bootId forces full backlog replay (null) even though sequence=50 > 10
        assertNull(newProcess.resolveLastEventSeq("deadbeef:10"));
        assertNull(oldProcess.resolveLastEventSeq("invalid:header"));
    }

    @Test
    void subscribeEvictsOldestClientsAtCapacityAndCleansUpOnShutdown() {
        LogBufferService service = new LogBufferService(50, 2);
        try {
            SseEmitter first = service.subscribe(null);
            SseEmitter second = service.subscribe(null);
            assertNotNull(first);
            assertNotNull(second);
            assertEquals(2, service.getActiveClientCount());

            SseEmitter third = service.subscribe(null);
            assertNotNull(third);
            assertEquals(2, service.getActiveClientCount());
        } finally {
            service.shutdown();
            assertEquals(0, service.getActiveClientCount());
        }
    }

    @Test
    void updateLimitsTrimsRingBufferAndEvictsExcessClients() {
        LogBufferService service = new LogBufferService(100, 4);
        try {
            for (int i = 1; i <= 90; i++) {
                service.append(Instant.ofEpochSecond(i), "INFO", "Test", "main", "Line " + i);
            }
            service.subscribe(null);
            service.subscribe(null);
            service.subscribe(null);
            assertEquals(3, service.getActiveClientCount());

            service.updateLimits(50, 2, 5_000L);

            List<LogEntry> recent = service.getRecent(100);
            assertEquals(50, recent.size());
            assertEquals(41L, recent.getFirst().seq());
            assertEquals(90L, recent.getLast().seq());
            assertEquals(2, service.getActiveClientCount());
        } finally {
            service.shutdown();
        }
    }

    @Test
    void abbreviatesFullyQualifiedLoggerName() {
        assertEquals("MoviePollingService",
            InMemoryLogAppender.abbreviateLogger("ar.com.martinrevert.movienotifier.service.MoviePollingService"));
        assertEquals("Simple", InMemoryLogAppender.abbreviateLogger("Simple"));
        assertTrue(InMemoryLogAppender.abbreviateLogger(null).isEmpty());
    }
}
