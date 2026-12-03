package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.model.MovieDetailsResponse;
import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Progressively backfills missing metadata (rating, language, genres, year, poster) for
 * historical {@link NotifiedMovie} rows created before those columns existed, and corrects
 * legacy {@code notified = null} rows that did not satisfy the baseline notification filters.
 */
@Service
public class MovieMetadataBackfillService {

    private static final Logger logger = LoggerFactory.getLogger(MovieMetadataBackfillService.class);
    private static final String REQUIRED_LANGUAGE = "en";
    private static final int MAX_CONCURRENT_FETCHES = 3;
    private static final int MAX_TRANSIENT_RETRIES = 3;
    private static final Duration TRANSIENT_RETRY_COOLDOWN = Duration.ofMinutes(5);
    private static final List<Integer> SENTINEL_EXCLUDED = List.of(-1);

    private final NotifiedMovieRepository notifiedMovieRepository;
    private final RestClient restClient;
    private final RuntimeConfigService runtimeConfigService;
    private final Supplier<String> apiBaseUrlSupplier;
    private final BooleanSupplier enabledSupplier;
    private final IntSupplier batchSizeSupplier;
    private final Clock clock;
    private final Set<Integer> unresolvableMovieIds = ConcurrentHashMap.newKeySet();
    private final Map<Integer, RetryState> transientFailures = new ConcurrentHashMap<>();
    private final AtomicBoolean completed = new AtomicBoolean(false);
    private final AtomicLong resetGeneration = new AtomicLong(0);

    @Autowired
    public MovieMetadataBackfillService(
        NotifiedMovieRepository notifiedMovieRepository,
        RestClient restClient,
        RuntimeConfigService runtimeConfigService,
        Clock clock
    ) {
        this.notifiedMovieRepository = notifiedMovieRepository;
        this.restClient = restClient;
        this.runtimeConfigService = runtimeConfigService;
        this.apiBaseUrlSupplier = runtimeConfigService::getApiBaseUrl;
        this.enabledSupplier = runtimeConfigService::isBackfillEnabled;
        this.batchSizeSupplier = runtimeConfigService::getBackfillBatchSize;
        this.clock = clock;
    }

    public MovieMetadataBackfillService(
        NotifiedMovieRepository notifiedMovieRepository,
        RestClient restClient,
        RuntimeConfigService runtimeConfigService,
        String apiBaseUrl,
        boolean enabled,
        int batchSize,
        Clock clock
    ) {
        String normalizedBase = normalizeBaseUrl(apiBaseUrl);
        int clampedBatchSize = Math.clamp(batchSize, 1, 50);
        this.notifiedMovieRepository = notifiedMovieRepository;
        this.restClient = restClient;
        this.runtimeConfigService = runtimeConfigService;
        this.apiBaseUrlSupplier = () -> normalizedBase;
        this.enabledSupplier = () -> enabled;
        this.batchSizeSupplier = () -> clampedBatchSize;
        this.clock = clock;
    }

    public MovieMetadataBackfillService(
        NotifiedMovieRepository notifiedMovieRepository,
        RestClient restClient,
        RuntimeConfigService runtimeConfigService,
        String apiBaseUrl,
        boolean enabled,
        int batchSize
    ) {
        this(notifiedMovieRepository, restClient, runtimeConfigService, apiBaseUrl, enabled, batchSize, Clock.systemUTC());
    }

    public void backfillBatch() {
        if (!enabledSupplier.getAsBoolean() || completed.get()) {
            return;
        }

        long generation = resetGeneration.get();
        Instant now = Instant.now(clock);
        Collection<Integer> excluded = buildExcludedIds(now);
        int currentBatchSize = Math.clamp(batchSizeSupplier.getAsInt(), 1, 50);
        List<NotifiedMovie> candidates = notifiedMovieRepository.findMoviesNeedingBackfill(
            excluded,
            PageRequest.of(0, currentBatchSize)
        );
        if (candidates.isEmpty()) {
            if (resetGeneration.get() == generation && transientFailures.isEmpty() && completed.compareAndSet(false, true)) {
                logger.info(
                    "Metadata backfill completed (unresolvable={}). Stopping scheduled backfill queries until restart.",
                    unresolvableMovieIds.size()
                );
            }
            return;
        }

        String currentApiBaseUrl = normalizeBaseUrl(apiBaseUrlSupplier.get());
        Map<Integer, FetchOutcome> outcomesById = fetchDetailsBatch(candidates, currentApiBaseUrl);
        if (resetGeneration.get() != generation) {
            return;
        }
        double baselineMinRating = runtimeConfigService.getDefaultMinRating();
        String baselineRequiredLanguage = runtimeConfigService.getDefaultRequiredLanguage();

        List<NotifiedMovie> updated = new ArrayList<>(candidates.size());
        int legacyMarkedSkipped = 0;
        int legacyMarkedNotified = 0;

        for (NotifiedMovie movie : candidates) {
            int movieId = movie.getMovieId();
            FetchOutcome outcome = outcomesById.get(movieId);
            if (outcome == null || outcome.status() == FetchStatus.TRANSIENT_ERROR) {
                recordTransientFailure(movieId, now);
                continue;
            }
            if (outcome.status() == FetchStatus.NOT_FOUND || outcome.movie() == null) {
                transientFailures.remove(movieId);
                unresolvableMovieIds.add(movieId);
                continue;
            }

            transientFailures.remove(movieId);
            MovieDetailsResponse.Movie details = outcome.movie();
            boolean changed = false;

            if (movie.getRating() == null && details.getRating() != null) {
                movie.setRating(details.getRating());
                changed = true;
            }
            if (movie.getLanguage() == null) {
                String lang = details.getLanguage() != null ? truncate(details.getLanguage().trim(), 16) : "";
                movie.setLanguage(lang);
                changed = true;
            }
            if (movie.getGenres() == null) {
                movie.setGenres(joinGenres(details.getGenres()));
                changed = true;
            }
            if (movie.getMovieYear() == null && details.getYear() != null && details.getYear() > 0) {
                movie.setMovieYear(details.getYear());
                changed = true;
            }
            if (movie.getPosterUrl() == null) {
                String poster = resolvePoster(details);
                if (poster != null) {
                    movie.setPosterUrl(truncate(poster, 512));
                    changed = true;
                }
            }

            // Legacy rows (inserted before the 'notified' column existed) had notified = null.
            // Only resolve eligibility once rating and language are actually known, using the
            // historical baseline threshold so later runtime threshold edits do not misclassify them.
            if (movie.getNotifiedFlag() == null && movie.getRating() != null && movie.getLanguage() != null) {
                boolean eligible = isEligible(movie.getLanguage(), movie.getRating(), baselineMinRating, baselineRequiredLanguage);
                movie.setNotified(eligible);
                changed = true;
                if (eligible) {
                    legacyMarkedNotified++;
                } else {
                    legacyMarkedSkipped++;
                }
            }

            if (changed) {
                updated.add(movie);
            }

            // Only exclude from future batches if any tracked column is still null (e.g. YTS omitted rating),
            // keeping the NOT IN list minimal once rows are completely backfilled.
            if (needsBackfill(movie)) {
                unresolvableMovieIds.add(movieId);
            }
        }

        if (!updated.isEmpty()) {
            notifiedMovieRepository.saveAll(updated);
            logger.info(
                "Backfilled metadata for {} movie(s) (legacy status resolved: notified={}, skipped={}).",
                updated.size(),
                legacyMarkedNotified,
                legacyMarkedSkipped
            );
        }
    }

    public boolean isCompleted() {
        return completed.get();
    }

    /**
     * Resets in-memory completion and retry state so backfill can run again on demand.
     */
    public void resetCompleted() {
        resetGeneration.incrementAndGet();
        completed.set(false);
        unresolvableMovieIds.clear();
        transientFailures.clear();
        logger.info("Metadata backfill state reset; pending rows will be scanned on next cycle.");
    }

    private Collection<Integer> buildExcludedIds(Instant now) {
        List<Integer> excluded = new ArrayList<>(unresolvableMovieIds.size() + transientFailures.size());
        excluded.addAll(unresolvableMovieIds);
        for (Map.Entry<Integer, RetryState> entry : transientFailures.entrySet()) {
            if (now.isBefore(entry.getValue().nextRetryAt())) {
                excluded.add(entry.getKey());
            }
        }
        return excluded.isEmpty() ? SENTINEL_EXCLUDED : excluded;
    }

    private void recordTransientFailure(int movieId, Instant now) {
        RetryState updated = transientFailures.compute(movieId, (_, prev) -> {
            int attempts = prev == null ? 1 : prev.attempts() + 1;
            Duration delay = TRANSIENT_RETRY_COOLDOWN.multipliedBy(attempts);
            return new RetryState(attempts, now.plus(delay));
        });
        if (updated.attempts() >= MAX_TRANSIENT_RETRIES) {
            transientFailures.remove(movieId);
            unresolvableMovieIds.add(movieId);
            logger.debug("Backfill gave up on movieId={} after {} transient failures.", movieId, updated.attempts());
        }
    }

    private static boolean needsBackfill(NotifiedMovie movie) {
        return movie.getRating() == null
            || movie.getLanguage() == null
            || movie.getGenres() == null
            || movie.getNotifiedFlag() == null;
    }

    private Map<Integer, FetchOutcome> fetchDetailsBatch(List<NotifiedMovie> movies, String baseUrl) {
        Semaphore limit = new Semaphore(MAX_CONCURRENT_FETCHES);
        Map<Integer, FetchOutcome> results = new LinkedHashMap<>(movies.size());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Map<Integer, CompletableFuture<FetchOutcome>> futures = new LinkedHashMap<>(movies.size());
            for (NotifiedMovie movie : movies) {
                int movieId = movie.getMovieId();
                futures.put(movieId, CompletableFuture.supplyAsync(() -> {
                    try {
                        limit.acquire();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return FetchOutcome.transientError();
                    }
                    try {
                        return fetchDetails(movieId, baseUrl);
                    } finally {
                        limit.release();
                    }
                }, executor));
            }
            for (Map.Entry<Integer, CompletableFuture<FetchOutcome>> entry : futures.entrySet()) {
                results.put(entry.getKey(), entry.getValue().join());
            }
        }
        return results;
    }

    private FetchOutcome fetchDetails(int movieId, String baseUrl) {
        try {
            MovieDetailsResponse response = restClient
                .get()
                .uri(baseUrl + "movie_details.json?movie_id={movieId}", movieId)
                .retrieve()
                .body(MovieDetailsResponse.class);
            if (response == null || response.getData() == null || response.getData().getMovie() == null) {
                return FetchOutcome.notFound();
            }
            return FetchOutcome.found(response.getData().getMovie());
        } catch (Exception e) {
            logger.debug("Backfill transient error fetching details for movieId={}: {}", movieId, e.getMessage());
            return FetchOutcome.transientError();
        }
    }

    private static boolean isEligible(String language, Double rating, double minRating, String requiredLanguage) {
        if (rating == null) {
            return false;
        }
        String effectiveRequired = (requiredLanguage == null || requiredLanguage.isBlank())
            ? REQUIRED_LANGUAGE
            : requiredLanguage;
        return RuntimeConfigService.matchesLanguage(language, effectiveRequired) && rating >= minRating;
    }

    private static String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return "https://movies-api.accel.li/api/v2/";
        }
        String trimmed = baseUrl.trim();
        return trimmed.endsWith("/") ? trimmed : trimmed + "/";
    }

    private static String resolvePoster(MovieDetailsResponse.Movie details) {
        if (details.getLargeCoverImage() != null && !details.getLargeCoverImage().isBlank()) {
            return details.getLargeCoverImage();
        }
        if (details.getMediumCoverImage() != null && !details.getMediumCoverImage().isBlank()) {
            return details.getMediumCoverImage();
        }
        return null;
    }

    private static String joinGenres(List<String> genres) {
        if (genres == null || genres.isEmpty()) {
            return "";
        }
        String joined = genres.stream()
            .filter(g -> g != null && !g.isBlank())
            .collect(Collectors.joining(", "));
        return truncate(joined, 255);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private enum FetchStatus {
        FOUND,
        NOT_FOUND,
        TRANSIENT_ERROR
    }

    private record FetchOutcome(FetchStatus status, MovieDetailsResponse.Movie movie) {
        static FetchOutcome found(MovieDetailsResponse.Movie movie) {
            return new FetchOutcome(FetchStatus.FOUND, movie);
        }

        static FetchOutcome notFound() {
            return new FetchOutcome(FetchStatus.NOT_FOUND, null);
        }

        static FetchOutcome transientError() {
            return new FetchOutcome(FetchStatus.TRANSIENT_ERROR, null);
        }
    }

    private record RetryState(int attempts, Instant nextRetryAt) {
    }
}
