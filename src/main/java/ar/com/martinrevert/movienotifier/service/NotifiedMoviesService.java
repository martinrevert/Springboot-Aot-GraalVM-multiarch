package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class NotifiedMoviesService {

    static final int DEFAULT_RECENT_DAYS_WINDOW = 15;

    private final NotifiedMovieRepository notifiedMovieRepository;
    private final int recentDaysWindow;
    private final Clock clock;

    /**
     * Creates the service with a configurable look-back window and clock.
     *
     * @param notifiedMovieRepository repository for persisted notified-movie records
     * @param recentDaysWindow number of days to look back when listing recent movies
     * @param clock clock used to calculate the look-back cutoff
     */
    @Autowired
    public NotifiedMoviesService(
        NotifiedMovieRepository notifiedMovieRepository,
        @Value("${movie.recent.days-window:15}") int recentDaysWindow,
        Clock clock
    ) {
        this.notifiedMovieRepository = notifiedMovieRepository;
        this.recentDaysWindow = recentDaysWindow;
        this.clock = clock;
    }

    /**
     * Convenience constructor defaulting to UTC system clock (useful in unit tests).
     *
     * @param notifiedMovieRepository repository for persisted notified-movie records
     * @param recentDaysWindow number of days to look back when listing recent movies
     */
    public NotifiedMoviesService(
        NotifiedMovieRepository notifiedMovieRepository,
        int recentDaysWindow
    ) {
        this(notifiedMovieRepository, recentDaysWindow, Clock.systemUTC());
    }

    /**
     * Returns all movies that were notified within the last {@code movie.recent.days-window} days
     * (default: {@value #DEFAULT_RECENT_DAYS_WINDOW}), ordered from most-recently notified to oldest.
     *
     * @return list of notified movies in the recent window
     */
    @Transactional(readOnly = true)
    public List<NotifiedMovie> getRecentlyNotifiedMovies() {
        LocalDateTime since = LocalDateTime.now(clock).minusDays(recentDaysWindow);
        return notifiedMovieRepository.findRecentlyNotified(since);
    }
}
