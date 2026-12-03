package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MovieCleanupServiceTest {

    @Mock
    private NotifiedMovieRepository notifiedMovieRepository;

    @Mock
    private RuntimeConfigService runtimeConfigService;

    private final Clock fixedClock = Clock.fixed(Instant.parse("2026-12-03T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void skipsScheduledCleanupWhenDisabled() {
        when(runtimeConfigService.isCleanupEnabled()).thenReturn(false);
        MovieCleanupService service = new MovieCleanupService(notifiedMovieRepository, runtimeConfigService, fixedClock);

        int deleted = service.cleanupExpiredMovies();

        assertEquals(0, deleted);
        assertNull(service.getLastCleanup().lastRunAt());
        assertEquals(0, service.getLastCleanup().lastDeletedCount());
        verify(notifiedMovieRepository, never()).deleteOlderThan(any());
    }

    @Test
    void deletesMoviesOlderThanConfiguredRetentionDaysAndRecordsSnapshot() {
        when(runtimeConfigService.isCleanupEnabled()).thenReturn(true);
        when(runtimeConfigService.getCleanupRetentionDays()).thenReturn(30);
        LocalDateTime expectedCutoff = LocalDateTime.of(2026, 11, 3, 10, 0);
        when(notifiedMovieRepository.deleteOlderThan(expectedCutoff)).thenReturn(7);

        MovieCleanupService service = new MovieCleanupService(notifiedMovieRepository, runtimeConfigService, fixedClock);

        int deleted = service.cleanupExpiredMovies();

        assertEquals(7, deleted);
        assertEquals(Instant.parse("2026-12-03T10:00:00Z"), service.getLastCleanup().lastRunAt());
        assertEquals(7, service.getLastCleanup().lastDeletedCount());
        verify(notifiedMovieRepository).deleteOlderThan(expectedCutoff);
    }

    @Test
    void runsForcedCleanupEvenWhenScheduledCleanupIsDisabled() {
        when(runtimeConfigService.getCleanupRetentionDays()).thenReturn(45);
        LocalDateTime expectedCutoff = LocalDateTime.of(2026, 10, 19, 10, 0);
        when(notifiedMovieRepository.deleteOlderThan(expectedCutoff)).thenReturn(3);

        MovieCleanupService service = new MovieCleanupService(notifiedMovieRepository, runtimeConfigService, fixedClock);

        int deleted = service.cleanupExpiredMovies(true);

        assertEquals(3, deleted);
        assertEquals(Instant.parse("2026-12-03T10:00:00Z"), service.getLastCleanup().lastRunAt());
        assertEquals(3, service.getLastCleanup().lastDeletedCount());
        verify(notifiedMovieRepository).deleteOlderThan(expectedCutoff);
    }
}
