package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Periodically purges persisted {@code notified_movies} rows whose {@code notifiedAt} timestamp
 * is older than the configured retention window (default: 30 days).
 */
@Service
public class MovieCleanupService {

    private static final Logger logger = LoggerFactory.getLogger(MovieCleanupService.class);

    private final NotifiedMovieRepository notifiedMovieRepository;
    private final RuntimeConfigService runtimeConfigService;
    private final Clock clock;
    private final AtomicReference<CleanupSnapshot> lastCleanup = new AtomicReference<>(new CleanupSnapshot(null, 0));

    @Autowired
    public MovieCleanupService(
        NotifiedMovieRepository notifiedMovieRepository,
        RuntimeConfigService runtimeConfigService,
        Clock clock
    ) {
        this.notifiedMovieRepository = notifiedMovieRepository;
        this.runtimeConfigService = runtimeConfigService;
        this.clock = clock;
    }

    /**
     * Runs the scheduled retention cleanup when enabled via runtime configuration.
     *
     * @return number of deleted movie rows
     */
    @Transactional
    public int cleanupExpiredMovies() {
        return cleanupExpiredMovies(false);
    }

    /**
     * Purges persisted movies older than {@code retentionDays}. When {@code force} is {@code true},
     * runs even if scheduled cleanup is currently paused.
     *
     * @param force bypasses the {@code cleanupEnabled} guard for on-demand execution
     * @return number of deleted movie rows
     */
    @Transactional
    public int cleanupExpiredMovies(boolean force) {
        if (!force && !runtimeConfigService.isCleanupEnabled()) {
            logger.debug("Daily movie cleanup is disabled via runtime configuration.");
            return 0;
        }

        int retentionDays = runtimeConfigService.getCleanupRetentionDays();
        Instant nowInstant = Instant.now(clock);
        LocalDateTime cutoff = LocalDateTime.now(clock).minusDays(retentionDays);

        int deleted = notifiedMovieRepository.deleteOlderThan(cutoff);
        lastCleanup.set(new CleanupSnapshot(nowInstant, deleted));

        if (deleted > 0) {
            logger.info("Movie retention cleanup deleted {} movie(s) older than {} days (cutoff={}).",
                deleted, retentionDays, cutoff);
        } else {
            logger.debug("Movie retention cleanup found 0 movies older than {} days (cutoff={}).",
                retentionDays, cutoff);
        }
        return deleted;
    }

    public CleanupSnapshot getLastCleanup() {
        return lastCleanup.get();
    }

    public record CleanupSnapshot(Instant lastRunAt, int lastDeletedCount) {
    }
}
