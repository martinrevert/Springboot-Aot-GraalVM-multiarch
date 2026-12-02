package ar.com.martinrevert.movienotifier.repository;

import ar.com.martinrevert.movienotifier.model.MovieDetailsResponse;
import ar.com.martinrevert.movienotifier.model.MovieResponse;
import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import ar.com.martinrevert.movienotifier.model.Subscription;
import ar.com.martinrevert.movienotifier.service.MoviePollingService;
import ar.com.martinrevert.movienotifier.service.NotificationService;
import ar.com.martinrevert.movienotifier.service.SubscriptionService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DataJpaTest(properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.datasource.url=jdbc:h2:mem:movienotifier_test;MODE=MariaDB;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
class RepositoriesDataJpaTest {

    @Autowired
    private NotifiedMovieRepository notifiedMovieRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void findExistingMovieIdsReturnsPersistedIdsInBatch() {
        notifiedMovieRepository.saveAll(List.of(
            new NotifiedMovie(101, "Movie A", LocalDateTime.of(2026, 11, 25, 10, 0), true),
            new NotifiedMovie(102, "Movie B", LocalDateTime.of(2026, 11, 26, 10, 0), false)
        ));
        entityManager.flush();
        entityManager.clear();

        List<Integer> existing = notifiedMovieRepository.findExistingMovieIds(List.of(101, 102, 999));

        assertEquals(2, existing.size());
        assertTrue(existing.containsAll(List.of(101, 102)));
        assertFalse(existing.contains(999));
    }

    @Test
    void findRecentlyNotifiedExcludesSkippedAndOldMoviesButIncludesLegacyNullFlag() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 11, 15, 0, 0);

        NotifiedMovie recentNotified = new NotifiedMovie(1, "Recent Notified", LocalDateTime.of(2026, 11, 20, 12, 0), true);
        NotifiedMovie recentSkipped = new NotifiedMovie(2, "Recent Skipped", LocalDateTime.of(2026, 11, 21, 12, 0), false);
        NotifiedMovie oldNotified = new NotifiedMovie(3, "Old Notified", LocalDateTime.of(2026, 11, 10, 12, 0), true);
        NotifiedMovie legacyNullFlag = new NotifiedMovie(4, "Legacy Row", LocalDateTime.of(2026, 11, 25, 12, 0), true);
        legacyNullFlag.setNotified(null);

        notifiedMovieRepository.saveAll(List.of(recentNotified, recentSkipped, oldNotified, legacyNullFlag));
        entityManager.flush();
        entityManager.clear();

        List<NotifiedMovie> recent = notifiedMovieRepository.findRecentlyNotified(cutoff);

        assertEquals(2, recent.size());
        assertEquals(4, recent.get(0).getMovieId());
        assertEquals(1, recent.get(1).getMovieId());
    }

    @Test
    void deleteByRegistrationTokenInDeletesMatchingTokensInBulk() {
        subscriptionRepository.saveAll(List.of(
            new Subscription("token-1"),
            new Subscription("token-2"),
            new Subscription("token-3")
        ));
        entityManager.flush();
        entityManager.clear();

        int deleted = subscriptionRepository.deleteByRegistrationTokenIn(List.of("token-1", "token-3"));

        assertEquals(2, deleted);
        List<Subscription> remaining = subscriptionRepository.findAll();
        assertEquals(1, remaining.size());
        assertEquals("token-2", remaining.get(0).getRegistrationToken());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void subscriptionServiceRecoversFromRealDuplicateInsertAcrossTransactions() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);
        java.util.concurrent.atomic.AtomicBoolean hideFirstLookup = new java.util.concurrent.atomic.AtomicBoolean(false);
        SubscriptionRepository racingRepo = (SubscriptionRepository) java.lang.reflect.Proxy.newProxyInstance(
            SubscriptionRepository.class.getClassLoader(),
            new Class<?>[]{SubscriptionRepository.class},
            (proxy, method, args) -> {
                if ("findByRegistrationToken".equals(method.getName()) && hideFirstLookup.compareAndSet(true, false)) {
                    return java.util.Optional.empty();
                }
                try {
                    return method.invoke(subscriptionRepository, args);
                } catch (java.lang.reflect.InvocationTargetException e) {
                    throw e.getTargetException();
                }
            }
        );

        SubscriptionService subscriptionService = new SubscriptionService(racingRepo, clock);
        try {
            Subscription first = subscriptionService.subscribe("real-tx-token");

            // Simulate a concurrent insert race: initial lookup returns empty, then real saveAndFlush hits the
            // unique constraint and must recover cleanly via a fresh lookup transaction.
            hideFirstLookup.set(true);
            Subscription recovered = subscriptionService.subscribe("real-tx-token");

            assertEquals(first.getId(), recovered.getId());
            assertEquals(1, subscriptionRepository.count());
        } finally {
            subscriptionRepository.deleteAll();
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void pollingServiceFallbackDoesNotOverwriteExistingRowWhenBatchCollides() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);
        LocalDateTime originalTimestamp = LocalDateTime.of(2026, 11, 20, 10, 0);
        try {
            // Movie 702 is already persisted before the poll cycle runs.
            notifiedMovieRepository.saveAndFlush(new NotifiedMovie(702, "Already Claimed", originalTimestamp, true));

            // Simulate a race where findExistingMovieIds didn't see 702 yet (e.g. concurrent poller inserted 702
            // between findExistingMovieIds and claimEligibleMovies).
            NotifiedMovieRepository racingRepo = (NotifiedMovieRepository) java.lang.reflect.Proxy.newProxyInstance(
                NotifiedMovieRepository.class.getClassLoader(),
                new Class<?>[]{NotifiedMovieRepository.class},
                (proxy, method, args) -> {
                    if ("findExistingMovieIds".equals(method.getName())) {
                        return List.of();
                    }
                    try {
                        return method.invoke(notifiedMovieRepository, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getTargetException();
                    }
                }
            );

            MovieResponse.Movie movieA = new MovieResponse.Movie();
            movieA.setId(701);
            movieA.setTitle("Brand New Movie");
            MovieResponse.Movie movieB = new MovieResponse.Movie();
            movieB.setId(702);
            movieB.setTitle("Already Claimed");

            MovieResponse.Data data = new MovieResponse.Data();
            data.setMovieCount(2);
            data.setMovies(List.of(movieA, movieB));
            MovieResponse response = new MovieResponse();
            response.setStatus("ok");
            response.setData(data);

            MovieDetailsResponse details = new MovieDetailsResponse();
            MovieDetailsResponse.Movie detailMovie = new MovieDetailsResponse.Movie();
            detailMovie.setLanguage("en");
            detailMovie.setRating(8.5);
            MovieDetailsResponse.Data detailData = new MovieDetailsResponse.Data();
            detailData.setMovie(detailMovie);
            details.setData(detailData);

            RestClient restClient = Mockito.mock(RestClient.class);
            RestClient.RequestHeadersUriSpec<?> uriSpec = Mockito.mock(RestClient.RequestHeadersUriSpec.class);
            RestClient.RequestHeadersSpec<?> listSpec = Mockito.mock(RestClient.RequestHeadersSpec.class);
            RestClient.ResponseSpec listResp = Mockito.mock(RestClient.ResponseSpec.class);
            RestClient.RequestHeadersSpec<?> detASpec = Mockito.mock(RestClient.RequestHeadersSpec.class);
            RestClient.ResponseSpec detAResp = Mockito.mock(RestClient.ResponseSpec.class);
            RestClient.RequestHeadersSpec<?> detBSpec = Mockito.mock(RestClient.RequestHeadersSpec.class);
            RestClient.ResponseSpec detBResp = Mockito.mock(RestClient.ResponseSpec.class);

            Mockito.doReturn(uriSpec).when(restClient).get();
            Mockito.doReturn(listSpec).when(uriSpec).uri("https://movies-api.accel.li/api/v2/list_movies.json");
            when(listSpec.retrieve()).thenReturn(listResp);
            when(listResp.body(MovieResponse.class)).thenReturn(response);

            Mockito.doReturn(detASpec).when(uriSpec)
                .uri("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}", 701);
            when(detASpec.retrieve()).thenReturn(detAResp);
            when(detAResp.body(MovieDetailsResponse.class)).thenReturn(details);

            Mockito.doReturn(detBSpec).when(uriSpec)
                .uri("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}", 702);
            when(detBSpec.retrieve()).thenReturn(detBResp);
            when(detBResp.body(MovieDetailsResponse.class)).thenReturn(details);

            NotificationService notificationService = Mockito.mock(NotificationService.class);
            MoviePollingService pollingService = new MoviePollingService(
                notificationService,
                restClient,
                racingRepo,
                MoviePollingService.DEFAULT_MIN_RATING,
                "https://movies-api.accel.li/api/v2/",
                clock
            );

            pollingService.pollMovies();

            // Movie 701 should be newly persisted and notified; movie 702 must NOT be re-notified or overwritten.
            verify(notificationService).sendMovieNotification(eq("Brand New Movie"), eq(701), any(), any(), eq("en"), eq(8.5));
            verify(notificationService, never()).sendMovieNotification(eq("Already Claimed"), eq(702), any(), any(), any(), any());
            assertTrue(notifiedMovieRepository.findById(701).isPresent());
            assertEquals(originalTimestamp, notifiedMovieRepository.findById(702).orElseThrow().getNotifiedAt());
        } finally {
            notifiedMovieRepository.deleteAll();
        }
    }
}
