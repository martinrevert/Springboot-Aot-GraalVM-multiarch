package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.model.MovieDetailsResponse;
import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MovieMetadataBackfillServiceTest {

    @Mock
    private NotifiedMovieRepository notifiedMovieRepository;

    @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS)
    private RestClient restClient;

    @Mock
    private RuntimeConfigService runtimeConfigService;

    private AtomicReference<Instant> currentTime;
    private MovieMetadataBackfillService backfillService;

    @BeforeEach
    void setUp() {
        currentTime = new AtomicReference<>(Instant.parse("2026-12-02T12:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentTime.get();
            }
        };
        backfillService = new MovieMetadataBackfillService(
            notifiedMovieRepository,
            restClient,
            runtimeConfigService,
            "https://movies-api.accel.li/api/v2/",
            true,
            15,
            mutableClock
        );
    }

    @Test
    void backfillsMetadataAndMarksIneligibleLegacyRowsAsSkippedUsingBaselineThreshold() {
        NotifiedMovie legacySkipped = new NotifiedMovie(101, "Low Rating Film", LocalDateTime.of(2026, 12, 2, 10, 0), true);
        legacySkipped.setNotified(null);

        NotifiedMovie legacyNotified = new NotifiedMovie(102, "Great Film", LocalDateTime.of(2026, 12, 2, 11, 0), true);
        legacyNotified.setNotified(null);

        when(notifiedMovieRepository.findMoviesNeedingBackfill(anyCollection(), any(Pageable.class)))
            .thenReturn(List.of(legacySkipped, legacyNotified));
        when(runtimeConfigService.getDefaultMinRating()).thenReturn(6.5);

        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(101))
            .retrieve().body(eq(MovieDetailsResponse.class)))
            .thenReturn(details("es", 5.8, List.of("Drama"), 2025, "https://img/101.jpg"));

        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(102))
            .retrieve().body(eq(MovieDetailsResponse.class)))
            .thenReturn(details("en", 7.9, List.of("Sci-Fi", "Thriller"), 2026, "https://img/102.jpg"));

        backfillService.backfillBatch();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotifiedMovie>> captor = ArgumentCaptor.forClass(List.class);
        verify(notifiedMovieRepository).saveAll(captor.capture());

        List<NotifiedMovie> saved = captor.getValue();
        assertEquals(2, saved.size());

        NotifiedMovie updatedSkipped = saved.get(0);
        assertEquals(5.8, updatedSkipped.getRating());
        assertEquals("es", updatedSkipped.getLanguage());
        assertEquals("Drama", updatedSkipped.getGenres());
        assertEquals(2025, updatedSkipped.getMovieYear());
        assertEquals("https://img/101.jpg", updatedSkipped.getPosterUrl());
        assertFalse(updatedSkipped.isNotified());
        assertEquals(Boolean.FALSE, updatedSkipped.getNotifiedFlag());

        NotifiedMovie updatedNotified = saved.get(1);
        assertEquals(7.9, updatedNotified.getRating());
        assertEquals("en", updatedNotified.getLanguage());
        assertEquals("Sci-Fi, Thriller", updatedNotified.getGenres());
        assertTrue(updatedNotified.isNotified());
        assertEquals(Boolean.TRUE, updatedNotified.getNotifiedFlag());
    }

    @Test
    void preservesExplicitNotifiedFlagWhenOnlyMetadataWasMissing() {
        NotifiedMovie explicitSkipped = new NotifiedMovie(201, "Already Skipped", LocalDateTime.of(2026, 12, 2, 10, 0), false);

        when(notifiedMovieRepository.findMoviesNeedingBackfill(anyCollection(), any(Pageable.class)))
            .thenReturn(List.of(explicitSkipped));
        when(runtimeConfigService.getDefaultMinRating()).thenReturn(6.5);

        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(201))
            .retrieve().body(eq(MovieDetailsResponse.class)))
            .thenReturn(details("en", 8.0, List.of("Action"), 2026, null));

        backfillService.backfillBatch();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotifiedMovie>> captor = ArgumentCaptor.forClass(List.class);
        verify(notifiedMovieRepository).saveAll(captor.capture());

        NotifiedMovie updated = captor.getValue().getFirst();
        assertEquals(8.0, updated.getRating());
        assertEquals("Action", updated.getGenres());
        assertFalse(updated.isNotified());
    }

    @Test
    void doesNotOverwriteLegacyNotifiedFlagWhenRatingIsNull() {
        NotifiedMovie legacyUnknownRating = new NotifiedMovie(301, "No Rating Yet", LocalDateTime.of(2026, 12, 2, 10, 0), true);
        legacyUnknownRating.setNotified(null);

        when(notifiedMovieRepository.findMoviesNeedingBackfill(anyCollection(), any(Pageable.class)))
            .thenReturn(List.of(legacyUnknownRating));
        when(runtimeConfigService.getDefaultMinRating()).thenReturn(6.5);

        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(301))
            .retrieve().body(eq(MovieDetailsResponse.class)))
            .thenReturn(details("en", null, List.of("Drama"), 2026, null));

        backfillService.backfillBatch();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotifiedMovie>> captor = ArgumentCaptor.forClass(List.class);
        verify(notifiedMovieRepository).saveAll(captor.capture());

        NotifiedMovie updated = captor.getValue().getFirst();
        assertNull(updated.getNotifiedFlag());
        assertEquals("en", updated.getLanguage());
        assertEquals("Drama", updated.getGenres());
    }

    @Test
    void retriesMovieAfterTransientErrorCooldownExpires() {
        NotifiedMovie movie = new NotifiedMovie(401, "Flaky API Movie", LocalDateTime.of(2026, 12, 2, 10, 0), false);

        when(notifiedMovieRepository.findMoviesNeedingBackfill(anyCollection(), any(Pageable.class)))
            .thenReturn(List.of(movie))
            .thenReturn(List.of())
            .thenReturn(List.of(movie));
        when(runtimeConfigService.getDefaultMinRating()).thenReturn(6.5);

        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(401))
            .retrieve().body(eq(MovieDetailsResponse.class)))
            .thenThrow(new RuntimeException("Read timed out"))
            .thenReturn(details("en", 7.4, List.of("Thriller"), 2026, null));

        // 1st attempt fails transiently -> placed in cooldown
        backfillService.backfillBatch();

        // 2nd attempt before cooldown expires -> movie 401 is excluded
        currentTime.set(currentTime.get().plus(Duration.ofMinutes(1)));
        backfillService.backfillBatch();

        // 3rd attempt after 5-minute cooldown expires -> movie 401 is retried and succeeds
        currentTime.set(currentTime.get().plus(Duration.ofMinutes(6)));
        backfillService.backfillBatch();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Integer>> excludedCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(notifiedMovieRepository, org.mockito.Mockito.times(3))
            .findMoviesNeedingBackfill(excludedCaptor.capture(), any(Pageable.class));
        assertTrue(excludedCaptor.getAllValues().get(1).contains(401));
        assertFalse(excludedCaptor.getAllValues().get(2).contains(401));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotifiedMovie>> savedCaptor = ArgumentCaptor.forClass(List.class);
        verify(notifiedMovieRepository).saveAll(savedCaptor.capture());
        assertEquals(7.4, savedCaptor.getValue().getFirst().getRating());
        assertFalse(backfillService.isCompleted());
    }

    @Test
    void stopsQueryingDatabaseOnceBackfillHasNoPendingOrRetryingMovies() {
        when(notifiedMovieRepository.findMoviesNeedingBackfill(anyCollection(), any(Pageable.class)))
            .thenReturn(List.of());

        backfillService.backfillBatch();
        assertTrue(backfillService.isCompleted());

        // Subsequent scheduled invocations should short-circuit without querying the repository
        backfillService.backfillBatch();
        backfillService.backfillBatch();

        verify(notifiedMovieRepository, org.mockito.Mockito.times(1))
            .findMoviesNeedingBackfill(anyCollection(), any(Pageable.class));
    }

    @Test
    void resetCompletedDuringInFlightBatchDiscardsStaleCompletionAndFailures() throws Exception {
        NotifiedMovie movie = new NotifiedMovie(501, "Reset Mid-Flight", LocalDateTime.of(2026, 12, 2, 10, 0), false);
        when(notifiedMovieRepository.findMoviesNeedingBackfill(anyCollection(), any(Pageable.class)))
            .thenReturn(List.of(movie));

        CountDownLatch fetchStarted = new CountDownLatch(1);
        CountDownLatch releaseFetch = new CountDownLatch(1);
        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(501))
            .retrieve().body(eq(MovieDetailsResponse.class)))
            .thenAnswer(_ -> {
                fetchStarted.countDown();
                assertTrue(releaseFetch.await(5, TimeUnit.SECONDS));
                return null;
            });

        Thread worker = new Thread(() -> backfillService.backfillBatch());
        worker.start();
        assertTrue(fetchStarted.await(5, TimeUnit.SECONDS));

        backfillService.resetCompleted();
        releaseFetch.countDown();
        worker.join(5000);

        assertFalse(backfillService.isCompleted());
        when(notifiedMovieRepository.findMoviesNeedingBackfill(anyCollection(), any(Pageable.class)))
            .thenReturn(List.of());
        backfillService.backfillBatch();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Integer>> excludedCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(notifiedMovieRepository, org.mockito.Mockito.times(2))
            .findMoviesNeedingBackfill(excludedCaptor.capture(), any(Pageable.class));
        assertFalse(excludedCaptor.getAllValues().get(1).contains(501));
    }

    private static MovieDetailsResponse details(String lang, Double rating, List<String> genres, Integer year, String poster) {
        MovieDetailsResponse.Movie movie = new MovieDetailsResponse.Movie();
        movie.setLanguage(lang);
        movie.setRating(rating);
        movie.setGenres(genres);
        movie.setYear(year);
        movie.setLargeCoverImage(poster);

        MovieDetailsResponse.Data data = new MovieDetailsResponse.Data();
        data.setMovie(movie);

        MovieDetailsResponse response = new MovieDetailsResponse();
        response.setData(data);
        return response;
    }
}
