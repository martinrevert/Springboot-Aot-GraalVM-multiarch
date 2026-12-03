package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.dto.MovieTableRowResponse;
import ar.com.martinrevert.movienotifier.dto.PagedMoviesResponse;
import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntSupplier;

@Service
public class NotifiedMoviesService {

    static final int DEFAULT_RECENT_DAYS_WINDOW = 15;
    private static final Set<String> ALLOWED_STATUSES = Set.of("ALL", "NOTIFIED", "SKIPPED");
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("notifiedAt", "rating", "title", "movieYear");

    private final NotifiedMovieRepository notifiedMovieRepository;
    private final IntSupplier recentDaysWindowSupplier;
    private final Clock clock;

    /**
     * Spring-managed constructor reading the recent-days window dynamically from {@link RuntimeConfigService}.
     */
    @Autowired
    public NotifiedMoviesService(
        NotifiedMovieRepository notifiedMovieRepository,
        RuntimeConfigService runtimeConfigService,
        Clock clock
    ) {
        this.notifiedMovieRepository = notifiedMovieRepository;
        this.recentDaysWindowSupplier = runtimeConfigService::getRecentDaysWindow;
        this.clock = clock;
    }

    /**
     * Creates the service with a fixed look-back window and clock (useful in unit tests).
     *
     * @param notifiedMovieRepository repository for persisted notified-movie records
     * @param recentDaysWindow number of days to look back when listing recent movies
     * @param clock clock used to calculate the look-back cutoff
     */
    public NotifiedMoviesService(
        NotifiedMovieRepository notifiedMovieRepository,
        int recentDaysWindow,
        Clock clock
    ) {
        this.notifiedMovieRepository = notifiedMovieRepository;
        this.recentDaysWindowSupplier = () -> recentDaysWindow;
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
     * Returns all movies that were notified within the configured recent days window
     * (default: {@value #DEFAULT_RECENT_DAYS_WINDOW}), ordered from most-recently notified to oldest.
     *
     * @return list of notified movies in the recent window
     */
    @Transactional(readOnly = true)
    public List<NotifiedMovie> getRecentlyNotifiedMovies() {
        LocalDateTime since = LocalDateTime.now(clock).minusDays(recentDaysWindowSupplier.getAsInt());
        return notifiedMovieRepository.findRecentlyNotified(since);
    }

    /**
     * Returns a paginated, searchable, sortable view of all persisted movies (notified and skipped).
     */
    @Transactional(readOnly = true)
    public PagedMoviesResponse getMoviesPage(
        int page,
        int size,
        String status,
        String query,
        String sortBy,
        String sortDir
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.clamp(size, 1, 100);
        String normalizedStatus = normalizeStatus(status);
        String normalizedQuery = (query == null || query.isBlank()) ? "" : escapeLikeWildcards(query.trim());
        Sort sort = buildSort(sortBy, sortDir);

        Page<NotifiedMovie> resultPage = notifiedMovieRepository.searchMovies(
            normalizedStatus,
            normalizedQuery,
            PageRequest.of(safePage, safeSize, sort)
        );

        List<MovieTableRowResponse> items = resultPage.getContent().stream()
            .map(MovieTableRowResponse::from)
            .toList();

        long totalNotified = notifiedMovieRepository.countNotified();
        long totalSkipped = notifiedMovieRepository.countSkipped();

        return new PagedMoviesResponse(
            items,
            resultPage.getNumber(),
            resultPage.getSize(),
            resultPage.getTotalElements(),
            resultPage.getTotalPages(),
            totalNotified,
            totalSkipped
        );
    }

    private static String escapeLikeWildcards(String input) {
        return input
            .replace("!", "!!")
            .replace("%", "!%")
            .replace("_", "!_");
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return "ALL";
        }
        String upper = status.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_STATUSES.contains(upper)) {
            throw new IllegalArgumentException("Invalid status filter '" + status + "'. Expected ALL, NOTIFIED, or SKIPPED.");
        }
        return upper;
    }

    private static Sort buildSort(String sortBy, String sortDir) {
        String field = (sortBy == null || sortBy.isBlank()) ? "notifiedAt" : sortBy.trim();
        if (!ALLOWED_SORT_FIELDS.contains(field)) {
            throw new IllegalArgumentException("Invalid sortBy field '" + sortBy + "'. Allowed: notifiedAt, rating, title, movieYear.");
        }
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return Sort.by(new Sort.Order(direction, field).nullsLast())
            .and(Sort.by(Sort.Direction.DESC, "movieId"));
    }
}
