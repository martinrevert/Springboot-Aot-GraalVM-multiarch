package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.model.MovieDetailsResponse;
import ar.com.martinrevert.movienotifier.model.MovieResponse;
import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MoviePollingServicePersistenceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS)
    private RestClient restClient;

    @Mock
    private NotificationService notificationService;

    @Mock
    private NotifiedMovieRepository notifiedMovieRepository;

    private MoviePollingService moviePollingService;

    @BeforeEach
    void setUp() {
        moviePollingService = new MoviePollingService(
            notificationService,
            restClient,
            notifiedMovieRepository,
            MoviePollingService.DEFAULT_MIN_RATING,
            "https://movies-api.accel.li/api/v2/",
            FIXED_CLOCK
        );
    }

    @Test
    void pollMoviesSavesMovieAndSendsNotificationForUnseenMovie() {
        MovieResponse response = createResponseWithMovie(12345, "Test Movie");
        MovieDetailsResponse detailsResponse = createDetailsResponse("en", 7.1);
        detailsResponse.getData().getMovie().setLargeCoverImage("https://img/details-12345.jpg");

        when(restClient.get().uri(anyString()).retrieve().body(eq(MovieResponse.class))).thenReturn(response);
        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(12345))
            .retrieve().body(eq(MovieDetailsResponse.class))).thenReturn(detailsResponse);
        when(notifiedMovieRepository.findExistingMovieIds(anyCollection())).thenReturn(List.of());
        when(notifiedMovieRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        moviePollingService.pollMovies();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotifiedMovie>> savedCaptor = ArgumentCaptor.forClass(List.class);

        InOrder inOrder = inOrder(notifiedMovieRepository, notificationService);
        inOrder.verify(notifiedMovieRepository).saveAll(savedCaptor.capture());
        inOrder.verify(notificationService).sendMovieNotification(
            eq("Test Movie"), eq(12345), eq("https://img/details-12345.jpg"), isNull(), eq("en"), eq(7.1)
        );

        List<NotifiedMovie> saved = savedCaptor.getValue();
        assertEquals(1, saved.size());
        assertEquals(12345, saved.get(0).getMovieId());
        assertEquals("https://img/details-12345.jpg", saved.get(0).getPosterUrl());
        assertTrue(saved.get(0).isNotified());
    }

    @Test
    void pollMoviesSkipsNotificationAndDetailsCallForAlreadyPersistedMovie() {
        MovieResponse response = createResponseWithMovie(12345, "Test Movie");

        when(restClient.get().uri(anyString()).retrieve().body(eq(MovieResponse.class))).thenReturn(response);
        when(notifiedMovieRepository.findExistingMovieIds(anyCollection())).thenReturn(List.of(12345));

        moviePollingService.pollMovies();

        verify(notificationService, never()).sendMovieNotification(anyString(), any(), any(), any(), any(), any());
        verify(notifiedMovieRepository, never()).saveAll(anyList());
        verify(restClient.get(), never()).uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(12345));
    }

    @Test
    void pollMoviesSkipsNotificationWhenMovieIsClaimedConcurrently() {
        MovieResponse response = createResponseWithMovie(12345, "Test Movie");
        MovieDetailsResponse detailsResponse = createDetailsResponse("en", 7.1);

        when(restClient.get().uri(anyString()).retrieve().body(eq(MovieResponse.class))).thenReturn(response);
        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(12345))
            .retrieve().body(eq(MovieDetailsResponse.class))).thenReturn(detailsResponse);
        when(notifiedMovieRepository.findExistingMovieIds(anyCollection())).thenReturn(List.of());
        when(notifiedMovieRepository.saveAll(anyList())).thenThrow(new DataIntegrityViolationException("Duplicate key"));
        when(notifiedMovieRepository.saveAndFlush(any(NotifiedMovie.class)))
            .thenThrow(new DataIntegrityViolationException("Duplicate key"));

        moviePollingService.pollMovies();

        verify(notificationService, never()).sendMovieNotification(anyString(), any(), any(), any(), any(), any());
    }

    @Test
    void pollMoviesMarksIneligibleLanguageMovieAsNotNotifiedWithoutSendingPush() {
        MovieResponse response = createResponseWithMovie(12345, "Test Movie");
        MovieDetailsResponse detailsResponse = createDetailsResponse("es", 8.0);

        when(restClient.get().uri(anyString()).retrieve().body(eq(MovieResponse.class))).thenReturn(response);
        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(12345))
            .retrieve().body(eq(MovieDetailsResponse.class))).thenReturn(detailsResponse);
        when(notifiedMovieRepository.findExistingMovieIds(anyCollection())).thenReturn(List.of());
        when(notifiedMovieRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        moviePollingService.pollMovies();

        verify(notificationService, never()).sendMovieNotification(anyString(), any(), any(), any(), any(), any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotifiedMovie>> savedCaptor = ArgumentCaptor.forClass(List.class);
        verify(notifiedMovieRepository).saveAll(savedCaptor.capture());
        assertFalse(savedCaptor.getValue().get(0).isNotified());
    }

    @Test
    void pollMoviesMarksIneligibleLowRatingMovieAsNotNotifiedWithoutSendingPush() {
        MovieResponse response = createResponseWithMovie(12345, "Test Movie");
        MovieDetailsResponse detailsResponse = createDetailsResponse("en", 6.4);

        when(restClient.get().uri(anyString()).retrieve().body(eq(MovieResponse.class))).thenReturn(response);
        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(12345))
            .retrieve().body(eq(MovieDetailsResponse.class))).thenReturn(detailsResponse);
        when(notifiedMovieRepository.findExistingMovieIds(anyCollection())).thenReturn(List.of());
        when(notifiedMovieRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        moviePollingService.pollMovies();

        verify(notificationService, never()).sendMovieNotification(anyString(), any(), any(), any(), any(), any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotifiedMovie>> savedCaptor = ArgumentCaptor.forClass(List.class);
        verify(notifiedMovieRepository).saveAll(savedCaptor.capture());
        assertFalse(savedCaptor.getValue().get(0).isNotified());
    }

    @Test
    void pollMoviesPreFiltersUsingListPayloadWithoutCallingDetailsEndpoint() {
        MovieResponse.Movie movie = new MovieResponse.Movie();
        movie.setId(555);
        movie.setTitle("Low Rated Non-English");
        movie.setLanguage("fr");
        movie.setRating(5.0);

        MovieResponse.Data data = new MovieResponse.Data();
        data.setMovieCount(1);
        data.setMovies(List.of(movie));

        MovieResponse response = new MovieResponse();
        response.setStatus("ok");
        response.setData(data);

        when(restClient.get().uri(anyString()).retrieve().body(eq(MovieResponse.class))).thenReturn(response);
        when(notifiedMovieRepository.findExistingMovieIds(anyCollection())).thenReturn(List.of());
        when(notifiedMovieRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        moviePollingService.pollMovies();

        verify(restClient.get(), never()).uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(555));
        verify(notificationService, never()).sendMovieNotification(anyString(), any(), any(), any(), any(), any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotifiedMovie>> savedCaptor = ArgumentCaptor.forClass(List.class);
        verify(notifiedMovieRepository).saveAll(savedCaptor.capture());
        assertEquals(555, savedCaptor.getValue().get(0).getMovieId());
        assertFalse(savedCaptor.getValue().get(0).isNotified());
    }

    @Test
    void pollMoviesDoesNotPersistMovieWhenDetailsFetchFailsSoItCanBeRetried() {
        MovieResponse response = createResponseWithMovie(12345, "Transient Failure Movie");

        when(restClient.get().uri(anyString()).retrieve().body(eq(MovieResponse.class))).thenReturn(response);
        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(12345))
            .retrieve().body(eq(MovieDetailsResponse.class))).thenThrow(new RuntimeException("Read timed out"));
        when(notifiedMovieRepository.findExistingMovieIds(anyCollection())).thenReturn(List.of());

        moviePollingService.pollMovies();

        verify(notifiedMovieRepository, never()).saveAll(anyList());
        verify(notifiedMovieRepository, never()).saveAndFlush(any(NotifiedMovie.class));
        verify(notificationService, never()).sendMovieNotification(anyString(), any(), any(), any(), any(), any());
    }

    @Test
    void pollMoviesUsesCustomConfiguredMinimumRating() {
        MoviePollingService customPollingService = new MoviePollingService(
            notificationService,
            restClient,
            notifiedMovieRepository,
            7.5,
            "https://movies-api.accel.li/api/v2/",
            FIXED_CLOCK
        );

        MovieResponse response = createResponseWithMovie(12345, "Test Movie");
        MovieDetailsResponse detailsResponse = createDetailsResponse("en", 7.0);

        when(restClient.get().uri(anyString()).retrieve().body(eq(MovieResponse.class))).thenReturn(response);
        when(restClient.get().uri(eq("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}"), eq(12345))
            .retrieve().body(eq(MovieDetailsResponse.class))).thenReturn(detailsResponse);
        when(notifiedMovieRepository.findExistingMovieIds(anyCollection())).thenReturn(List.of());
        when(notifiedMovieRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        customPollingService.pollMovies();

        verify(notificationService, never()).sendMovieNotification(anyString(), any(), any(), any(), any(), any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotifiedMovie>> savedCaptor = ArgumentCaptor.forClass(List.class);
        verify(notifiedMovieRepository).saveAll(savedCaptor.capture());
        assertFalse(savedCaptor.getValue().get(0).isNotified());
    }

    @Test
    void pollMoviesSkipsProcessingWhenApiStatusIsNotOk() {
        MovieResponse response = createResponseWithMovie(12345, "Test Movie");
        response.setStatus("error");
        response.setStatusMessage("Rate limited");

        when(restClient.get().uri(anyString()).retrieve().body(eq(MovieResponse.class))).thenReturn(response);

        moviePollingService.pollMovies();

        verify(notifiedMovieRepository, never()).findExistingMovieIds(anyCollection());
        verify(notificationService, never()).sendMovieNotification(anyString(), any(), any(), any(), any(), any());
    }

    @Test
    void pollMoviesFetchesMultipleUnseenMoviesInParallelAndHandlesMixedOutcomes() {
        MovieResponse.Movie eligibleMovie = new MovieResponse.Movie();
        eligibleMovie.setId(101);
        eligibleMovie.setTitle("Eligible Movie");

        MovieResponse.Movie ineligibleMovie = new MovieResponse.Movie();
        ineligibleMovie.setId(102);
        ineligibleMovie.setTitle("Low Rating Movie");

        MovieResponse.Movie failingMovie = new MovieResponse.Movie();
        failingMovie.setId(103);
        failingMovie.setTitle("Transient Failure");

        MovieResponse.Data data = new MovieResponse.Data();
        data.setMovieCount(3);
        data.setMovies(List.of(eligibleMovie, ineligibleMovie, failingMovie));

        MovieResponse response = new MovieResponse();
        response.setStatus("ok");
        response.setData(data);

        RestClient.RequestHeadersUriSpec<?> uriSpec = org.mockito.Mockito.mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> listHeadersSpec = org.mockito.Mockito.mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec listResponseSpec = org.mockito.Mockito.mock(RestClient.ResponseSpec.class);

        RestClient.RequestHeadersSpec<?> details101Headers = org.mockito.Mockito.mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec details101Response = org.mockito.Mockito.mock(RestClient.ResponseSpec.class);

        RestClient.RequestHeadersSpec<?> details102Headers = org.mockito.Mockito.mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec details102Response = org.mockito.Mockito.mock(RestClient.ResponseSpec.class);

        RestClient.RequestHeadersSpec<?> details103Headers = org.mockito.Mockito.mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec details103Response = org.mockito.Mockito.mock(RestClient.ResponseSpec.class);

        RestClient localRestClient = org.mockito.Mockito.mock(RestClient.class);
        org.mockito.Mockito.doReturn(uriSpec).when(localRestClient).get();
        org.mockito.Mockito.doReturn(listHeadersSpec).when(uriSpec).uri("https://movies-api.accel.li/api/v2/list_movies.json");
        when(listHeadersSpec.retrieve()).thenReturn(listResponseSpec);
        when(listResponseSpec.body(MovieResponse.class)).thenReturn(response);

        org.mockito.Mockito.doReturn(details101Headers).when(uriSpec)
            .uri("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}", 101);
        when(details101Headers.retrieve()).thenReturn(details101Response);
        when(details101Response.body(MovieDetailsResponse.class)).thenReturn(createDetailsResponse("en", 8.2));

        org.mockito.Mockito.doReturn(details102Headers).when(uriSpec)
            .uri("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}", 102);
        when(details102Headers.retrieve()).thenReturn(details102Response);
        when(details102Response.body(MovieDetailsResponse.class)).thenReturn(createDetailsResponse("en", 5.0));

        org.mockito.Mockito.doReturn(details103Headers).when(uriSpec)
            .uri("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}", 103);
        when(details103Headers.retrieve()).thenReturn(details103Response);
        when(details103Response.body(MovieDetailsResponse.class)).thenThrow(new RuntimeException("Timeout"));

        when(notifiedMovieRepository.findExistingMovieIds(anyCollection())).thenReturn(List.of());
        when(notifiedMovieRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        MoviePollingService parallelService = new MoviePollingService(
            notificationService,
            localRestClient,
            notifiedMovieRepository,
            MoviePollingService.DEFAULT_MIN_RATING,
            "https://movies-api.accel.li/api/v2/",
            FIXED_CLOCK
        );

        parallelService.pollMovies();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotifiedMovie>> savedCaptor = ArgumentCaptor.forClass(List.class);
        verify(notifiedMovieRepository, times(2)).saveAll(savedCaptor.capture());

        List<NotifiedMovie> skippedBatch = savedCaptor.getAllValues().get(0);
        List<NotifiedMovie> eligibleBatch = savedCaptor.getAllValues().get(1);
        assertEquals(1, skippedBatch.size());
        assertEquals(102, skippedBatch.get(0).getMovieId());
        assertFalse(skippedBatch.get(0).isNotified());

        assertEquals(1, eligibleBatch.size());
        assertEquals(101, eligibleBatch.get(0).getMovieId());
        assertTrue(eligibleBatch.get(0).isNotified());

        verify(notificationService).sendMovieNotification(eq("Eligible Movie"), eq(101), isNull(), isNull(), eq("en"), eq(8.2));
        verify(notificationService, never()).sendMovieNotification(eq("Low Rating Movie"), any(), any(), any(), any(), any());
        verify(notificationService, never()).sendMovieNotification(eq("Transient Failure"), any(), any(), any(), any(), any());
    }

    @Test
    void pollMoviesContinuesNotifyingRemainingClaimedMoviesWhenOneNotificationThrows() {
        MovieResponse.Movie first = new MovieResponse.Movie();
        first.setId(201);
        first.setTitle("First Movie");

        MovieResponse.Movie second = new MovieResponse.Movie();
        second.setId(202);
        second.setTitle("Second Movie");

        MovieResponse.Data data = new MovieResponse.Data();
        data.setMovieCount(2);
        data.setMovies(List.of(first, second));

        MovieResponse response = new MovieResponse();
        response.setStatus("ok");
        response.setData(data);

        RestClient.RequestHeadersUriSpec<?> uriSpec = org.mockito.Mockito.mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> listHeadersSpec = org.mockito.Mockito.mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec listResponseSpec = org.mockito.Mockito.mock(RestClient.ResponseSpec.class);
        RestClient.RequestHeadersSpec<?> details201Headers = org.mockito.Mockito.mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec details201Response = org.mockito.Mockito.mock(RestClient.ResponseSpec.class);
        RestClient.RequestHeadersSpec<?> details202Headers = org.mockito.Mockito.mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec details202Response = org.mockito.Mockito.mock(RestClient.ResponseSpec.class);

        RestClient localRestClient = org.mockito.Mockito.mock(RestClient.class);
        org.mockito.Mockito.doReturn(uriSpec).when(localRestClient).get();
        org.mockito.Mockito.doReturn(listHeadersSpec).when(uriSpec).uri("https://movies-api.accel.li/api/v2/list_movies.json");
        when(listHeadersSpec.retrieve()).thenReturn(listResponseSpec);
        when(listResponseSpec.body(MovieResponse.class)).thenReturn(response);

        org.mockito.Mockito.doReturn(details201Headers).when(uriSpec)
            .uri("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}", 201);
        when(details201Headers.retrieve()).thenReturn(details201Response);
        when(details201Response.body(MovieDetailsResponse.class)).thenReturn(createDetailsResponse("en", 8.0));

        org.mockito.Mockito.doReturn(details202Headers).when(uriSpec)
            .uri("https://movies-api.accel.li/api/v2/movie_details.json?movie_id={movieId}", 202);
        when(details202Headers.retrieve()).thenReturn(details202Response);
        when(details202Response.body(MovieDetailsResponse.class)).thenReturn(createDetailsResponse("en", 7.8));

        when(notifiedMovieRepository.findExistingMovieIds(anyCollection())).thenReturn(List.of());
        when(notifiedMovieRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new RuntimeException("Transient FCM failure"))
            .when(notificationService)
            .sendMovieNotification(eq("First Movie"), eq(201), any(), any(), any(), any());

        MoviePollingService service = new MoviePollingService(
            notificationService,
            localRestClient,
            notifiedMovieRepository,
            MoviePollingService.DEFAULT_MIN_RATING,
            "https://movies-api.accel.li/api/v2/",
            FIXED_CLOCK
        );

        service.pollMovies();

        verify(notificationService).sendMovieNotification(eq("First Movie"), eq(201), isNull(), isNull(), eq("en"), eq(8.0));
        verify(notificationService).sendMovieNotification(eq("Second Movie"), eq(202), isNull(), isNull(), eq("en"), eq(7.8));
    }

    private MovieResponse createResponseWithMovie(int id, String title) {
        MovieResponse.Movie movie = new MovieResponse.Movie();
        movie.setId(id);
        movie.setTitle(title);

        MovieResponse.Data data = new MovieResponse.Data();
        data.setMovieCount(1);
        data.setMovies(List.of(movie));

        MovieResponse response = new MovieResponse();
        response.setStatus("ok");
        response.setStatusMessage("Query was successful");
        response.setData(data);

        return response;
    }

    private MovieDetailsResponse createDetailsResponse(String language, Double rating) {
        MovieDetailsResponse.Movie movie = new MovieDetailsResponse.Movie();
        movie.setLanguage(language);
        movie.setRating(rating);

        MovieDetailsResponse.Data data = new MovieDetailsResponse.Data();
        data.setMovie(movie);

        MovieDetailsResponse response = new MovieDetailsResponse();
        response.setData(data);
        return response;
    }
}
