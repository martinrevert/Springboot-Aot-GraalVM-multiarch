package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.model.MovieDetailsResponse;
import ar.com.martinrevert.movienotifier.model.MovieResponse;
import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

@Service
public class MoviePollingService {

    private static final Logger logger = LoggerFactory.getLogger(MoviePollingService.class);
    private static final String REQUIRED_LANGUAGE = "en";
    private static final int MAX_CONCURRENT_DETAIL_FETCHES = 4;
    public static final double DEFAULT_MIN_RATING = 6.5;

    private final RestClient restClient;
    private final NotificationService notificationService;
    private final NotifiedMovieRepository notifiedMovieRepository;
    private final double minRating;
    private final String apiBaseUrl;
    private final Clock clock;

    /**
     * Creates the polling service with a configurable minimum rating threshold, API base URL, and clock.
     *
     * @param notificationService service used to send push notifications
     * @param restClient HTTP client used to call the movies API
     * @param notifiedMovieRepository repository used for deduplication persistence
     * @param minRating minimum IMDb rating required to trigger notifications
     * @param apiBaseUrl base URL of the movies API (e.g. https://movies-api.accel.li/api/v2/)
     * @param clock clock used for persistence timestamps
     */
    @Autowired
    public MoviePollingService(
        NotificationService notificationService,
        RestClient restClient,
        NotifiedMovieRepository notifiedMovieRepository,
        @Value("${movie.polling.min-rating:6.5}") double minRating,
        @Value("${movie.api.base-url}") String apiBaseUrl,
        Clock clock
    ) {
        this.restClient = restClient;
        this.notificationService = notificationService;
        this.notifiedMovieRepository = notifiedMovieRepository;
        this.minRating = minRating;
        this.apiBaseUrl = apiBaseUrl.endsWith("/") ? apiBaseUrl : apiBaseUrl + "/";
        this.clock = clock;
    }

    /**
     * Convenience constructor defaulting to UTC system clock (useful in unit tests).
     */
    public MoviePollingService(
        NotificationService notificationService,
        RestClient restClient,
        NotifiedMovieRepository notifiedMovieRepository,
        double minRating,
        String apiBaseUrl
    ) {
        this(notificationService, restClient, notifiedMovieRepository, minRating, apiBaseUrl, Clock.systemUTC());
    }

    /**
     * Convenience constructor using default minimum rating and UTC system clock (useful in unit tests).
     */
    public MoviePollingService(
        NotificationService notificationService,
        RestClient restClient,
        NotifiedMovieRepository notifiedMovieRepository,
        String apiBaseUrl
    ) {
        this(notificationService, restClient, notifiedMovieRepository, DEFAULT_MIN_RATING, apiBaseUrl, Clock.systemUTC());
    }

    /**
     * Polls YTS for movies, filters unseen entries in batches, fetches details in parallel using virtual threads,
     * persists outcomes, and notifies subscribers about eligible new releases.
     */
    @Scheduled(fixedDelayString = "${movie.polling.fixed-delay-ms:${movie.polling.fixed-rate-ms:60000}}")
    public void pollMovies() {
        logger.info("Polling for new movies from {}...", apiBaseUrl);
        String url = apiBaseUrl + "list_movies.json";
        try {
            MovieResponse response = restClient
                .get()
                .uri(url)
                .retrieve()
                .body(MovieResponse.class);

            if (response == null || response.getData() == null || response.getData().getMovies() == null) {
                logger.warn("Movie API response was null or empty.");
                return;
            }

            if (response.getStatus() != null && !"ok".equalsIgnoreCase(response.getStatus().trim())) {
                logger.warn("Movie API returned non-ok status='{}' message='{}'",
                    response.getStatus(), response.getStatusMessage());
                return;
            }

            List<MovieResponse.Movie> rawMovies = response.getData().getMovies();
            if (rawMovies.isEmpty()) {
                logger.info("Movie API returned 0 movies.");
                return;
            }

            // Deduplicate candidate IDs within the same payload preserving order.
            Map<Integer, MovieResponse.Movie> uniqueCandidates = new LinkedHashMap<>();
            for (MovieResponse.Movie movie : rawMovies) {
                if (movie != null && movie.getId() > 0) {
                    uniqueCandidates.putIfAbsent(movie.getId(), movie);
                }
            }
            if (uniqueCandidates.isEmpty()) {
                return;
            }

            // Single batch DB query instead of N existsById calls.
            Set<Integer> existingIds = new HashSet<>(
                notifiedMovieRepository.findExistingMovieIds(uniqueCandidates.keySet())
            );

            List<MovieResponse.Movie> unseenMovies = uniqueCandidates.values().stream()
                .filter(movie -> !existingIds.contains(movie.getId()))
                .toList();

            if (unseenMovies.isEmpty()) {
                logger.info("Poll finished: checked {} movie(s), no new movies found.", uniqueCandidates.size());
                return;
            }

            LocalDateTime now = LocalDateTime.now(clock);
            List<NotifiedMovie> skippedMovies = new ArrayList<>();
            List<MovieResponse.Movie> moviesNeedingDetails = new ArrayList<>();

            for (MovieResponse.Movie movie : unseenMovies) {
                if (hasPreFilterData(movie) && !isEligibleForNotification(movie.getLanguage(), movie.getRating())) {
                    String title = resolveMovieTitle(movie);
                    logger.info(
                        "Skipping movie '{}' (ID: {}) via list pre-filter. language='{}' rating={}",
                        title, movie.getId(), movie.getLanguage(), movie.getRating()
                    );
                    skippedMovies.add(new NotifiedMovie(movie.getId(), title, now, false));
                } else {
                    moviesNeedingDetails.add(movie);
                }
            }

            Map<Integer, DetailFetchResult> fetchedDetails = fetchDetailsInParallel(moviesNeedingDetails);

            List<EligibleMovieCandidate> eligibleCandidates = new ArrayList<>();
            for (MovieResponse.Movie movie : moviesNeedingDetails) {
                String movieTitle = resolveMovieTitle(movie);
                DetailFetchResult result = fetchedDetails.get(movie.getId());

                if (result == null || !result.fetchSucceeded()) {
                    // Do not mark as processed so transient detail-API failures are retried next cycle.
                    logger.warn("Skipping persistence for movie '{}' (ID: {}) because details fetch failed; will retry.",
                        movieTitle, movie.getId());
                    continue;
                }

                MovieDetailsResponse.Movie details = result.movie();
                String language = firstNonBlank(details.getLanguage(), movie.getLanguage());
                Double rating = details.getRating() != null ? details.getRating() : movie.getRating();
                List<String> genres = (details.getGenres() != null && !details.getGenres().isEmpty())
                    ? details.getGenres()
                    : movie.getGenres();
                String countryOrLanguage = firstNonBlank(details.getCountry(), language);

                if (!isEligibleForNotification(language, rating)) {
                    logger.info(
                        "Skipping movie '{}' (ID: {}) because it does not match notification filters. language='{}' rating={}",
                        movieTitle, movie.getId(), language, rating
                    );
                    skippedMovies.add(new NotifiedMovie(movie.getId(), movieTitle, now, false));
                    continue;
                }

                eligibleCandidates.add(new EligibleMovieCandidate(
                    new NotifiedMovie(movie.getId(), movieTitle, now, true),
                    movieTitle,
                    movie.getId(),
                    resolvePosterUrl(movie),
                    genres,
                    countryOrLanguage,
                    rating
                ));
            }

            if (!skippedMovies.isEmpty()) {
                saveAllSafely(skippedMovies);
            }

            int newMoviesCount = 0;
            if (!eligibleCandidates.isEmpty()) {
                List<NotifiedMovie> claimedMovies = claimEligibleMovies(eligibleCandidates);
                Set<Integer> claimedIds = new HashSet<>(claimedMovies.size());
                for (NotifiedMovie claimed : claimedMovies) {
                    claimedIds.add(claimed.getMovieId());
                }

                for (EligibleMovieCandidate candidate : eligibleCandidates) {
                    if (!claimedIds.contains(candidate.movieId())) {
                        continue;
                    }
                    try {
                        notificationService.sendMovieNotification(
                            candidate.title(),
                            candidate.movieId(),
                            candidate.posterUrl(),
                            candidate.genres(),
                            candidate.countryOrLanguage(),
                            candidate.rating()
                        );
                        logger.info("Found new eligible movie: {} (ID: {})", candidate.title(), candidate.movieId());
                        newMoviesCount++;
                    } catch (RuntimeException e) {
                        logger.error("Failed to dispatch notification for movie '{}' (ID: {})",
                            candidate.title(), candidate.movieId(), e);
                    }
                }
            }

            logger.info("Poll finished: checked={} unseen={} notified={}.",
                uniqueCandidates.size(), unseenMovies.size(), newMoviesCount);
        } catch (Exception e) {
            logger.error("Error while polling for movies", e);
        }
    }

    private Map<Integer, DetailFetchResult> fetchDetailsInParallel(List<MovieResponse.Movie> movies) {
        if (movies.isEmpty()) {
            return Map.of();
        }
        if (movies.size() == 1) {
            MovieResponse.Movie single = movies.get(0);
            return Map.of(single.getId(), fetchMovieDetails(single.getId()));
        }

        Semaphore concurrencyLimit = new Semaphore(MAX_CONCURRENT_DETAIL_FETCHES);
        Map<Integer, DetailFetchResult> results = new HashMap<>(movies.size());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Map<Integer, CompletableFuture<DetailFetchResult>> futures = new LinkedHashMap<>(movies.size());
            for (MovieResponse.Movie movie : movies) {
                int movieId = movie.getId();
                futures.put(movieId, CompletableFuture.supplyAsync(() -> {
                    try {
                        concurrencyLimit.acquire();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return DetailFetchResult.failed();
                    }
                    try {
                        return fetchMovieDetails(movieId);
                    } finally {
                        concurrencyLimit.release();
                    }
                }, executor));
            }
            for (Map.Entry<Integer, CompletableFuture<DetailFetchResult>> entry : futures.entrySet()) {
                results.put(entry.getKey(), entry.getValue().join());
            }
        }
        return results;
    }

    private List<NotifiedMovie> claimEligibleMovies(List<EligibleMovieCandidate> candidates) {
        List<NotifiedMovie> entities = candidates.stream()
            .map(EligibleMovieCandidate::entity)
            .toList();
        return saveAllSafely(entities);
    }

    private List<NotifiedMovie> saveAllSafely(List<NotifiedMovie> entities) {
        try {
            return notifiedMovieRepository.saveAll(entities);
        } catch (DataIntegrityViolationException batchEx) {
            // Concurrent poll cycle claimed one or more IDs; fall back per-entity with fresh Persistable instances
            // so @PostPersist mutations from the rolled-back batch cannot turn persist() into merge().
            List<NotifiedMovie> saved = new ArrayList<>(entities.size());
            for (NotifiedMovie entity : entities) {
                try {
                    NotifiedMovie freshEntity = new NotifiedMovie(
                        entity.getMovieId(),
                        entity.getTitle(),
                        entity.getNotifiedAt(),
                        entity.isNotified()
                    );
                    saved.add(notifiedMovieRepository.saveAndFlush(freshEntity));
                } catch (DataIntegrityViolationException itemEx) {
                    logger.debug("Movie already claimed by another poll cycle: {}", entity.getMovieId());
                }
            }
            return saved;
        }
    }

    private boolean hasPreFilterData(MovieResponse.Movie movie) {
        return movie.getLanguage() != null && !movie.getLanguage().isBlank() && movie.getRating() != null;
    }

    private String resolveMovieTitle(MovieResponse.Movie movie) {
        if (movie.getTitle() != null && !movie.getTitle().isBlank()) {
            return movie.getTitle();
        }
        if (movie.getTitleLong() != null && !movie.getTitleLong().isBlank()) {
            return movie.getTitleLong();
        }
        return "Movie " + movie.getId();
    }

    private String resolvePosterUrl(MovieResponse.Movie movie) {
        if (movie.getLargeCoverImage() != null && !movie.getLargeCoverImage().isBlank()) {
            return movie.getLargeCoverImage();
        }
        if (movie.getMediumCoverImage() != null && !movie.getMediumCoverImage().isBlank()) {
            return movie.getMediumCoverImage();
        }
        return null;
    }

    private DetailFetchResult fetchMovieDetails(Integer movieId) {
        try {
            MovieDetailsResponse detailsResponse = restClient
                .get()
                .uri(apiBaseUrl + "movie_details.json?movie_id={movieId}", movieId)
                .retrieve()
                .body(MovieDetailsResponse.class);

            if (detailsResponse == null || detailsResponse.getData() == null || detailsResponse.getData().getMovie() == null) {
                return DetailFetchResult.failed();
            }
            return DetailFetchResult.success(detailsResponse.getData().getMovie());
        } catch (Exception e) {
            logger.warn("Could not fetch movie details for id={}: {}", movieId, e.getMessage());
            return DetailFetchResult.failed();
        }
    }

    private boolean isEligibleForNotification(String language, Double rating) {
        if (language == null || rating == null) {
            return false;
        }
        return REQUIRED_LANGUAGE.equalsIgnoreCase(language.trim()) && rating >= minRating;
    }

    private String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        return fallback;
    }

    private record DetailFetchResult(MovieDetailsResponse.Movie movie, boolean fetchSucceeded) {
        static DetailFetchResult success(MovieDetailsResponse.Movie movie) {
            return new DetailFetchResult(movie, true);
        }

        static DetailFetchResult failed() {
            return new DetailFetchResult(null, false);
        }
    }

    private record EligibleMovieCandidate(
        NotifiedMovie entity,
        String title,
        Integer movieId,
        String posterUrl,
        List<String> genres,
        String countryOrLanguage,
        Double rating
    ) {
    }
}
