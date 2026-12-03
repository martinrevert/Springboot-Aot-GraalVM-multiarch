package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.dto.PagedMoviesResponse;
import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotifiedMoviesServiceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    @Mock
    private NotifiedMovieRepository notifiedMovieRepository;

    private NotifiedMoviesService service;

    @BeforeEach
    void setUp() {
        service = new NotifiedMoviesService(
            notifiedMovieRepository,
            NotifiedMoviesService.DEFAULT_RECENT_DAYS_WINDOW,
            FIXED_CLOCK
        );
    }

    @Test
    void getRecentlyNotifiedMoviesReturnsRepositoryResults() {
        NotifiedMovie movie = new NotifiedMovie(1, "Test Movie");
        when(notifiedMovieRepository.findRecentlyNotified(any(LocalDateTime.class)))
            .thenReturn(List.of(movie));

        List<NotifiedMovie> result = service.getRecentlyNotifiedMovies();

        assertEquals(1, result.size());
        assertEquals(1, result.get(0).getMovieId());
        assertEquals("Test Movie", result.get(0).getTitle());
    }

    @Test
    void getRecentlyNotifiedMoviesPassesExact15DayCutoffFromClock() {
        when(notifiedMovieRepository.findRecentlyNotified(any(LocalDateTime.class)))
            .thenReturn(List.of());

        service.getRecentlyNotifiedMovies();

        ArgumentCaptor<LocalDateTime> captor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(notifiedMovieRepository).findRecentlyNotified(captor.capture());

        LocalDateTime expectedCutoff = LocalDateTime.of(2026, 11, 16, 12, 0, 0);
        assertEquals(expectedCutoff, captor.getValue());
    }

    @Test
    void getRecentlyNotifiedMoviesReturnsEmptyListWhenNoneFound() {
        when(notifiedMovieRepository.findRecentlyNotified(any(LocalDateTime.class)))
            .thenReturn(List.of());

        List<NotifiedMovie> result = service.getRecentlyNotifiedMovies();

        assertTrue(result.isEmpty());
    }

    @Test
    void getRecentlyNotifiedMoviesReturnsMultipleMoviesInOrder() {
        NotifiedMovie newer = new NotifiedMovie(2, "Newer Movie");
        NotifiedMovie older = new NotifiedMovie(1, "Older Movie");
        when(notifiedMovieRepository.findRecentlyNotified(any(LocalDateTime.class)))
            .thenReturn(List.of(newer, older));

        List<NotifiedMovie> result = service.getRecentlyNotifiedMovies();

        assertEquals(2, result.size());
        assertEquals(2, result.get(0).getMovieId());
        assertEquals(1, result.get(1).getMovieId());
    }

    @Test
    void getMoviesPageClampsBoundsEscapesLikeWildcardsAndBuildsSort() {
        NotifiedMovie movie = new NotifiedMovie(
            77, "100% Pure_Action!", LocalDateTime.of(2026, 12, 1, 10, 0), true, 8.1, "en", "Action", 2025, null
        );
        when(notifiedMovieRepository.searchMovies(eq("NOTIFIED"), eq("100!% Pure!_Action!!"), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(movie), PageRequest.of(0, 100), 1));
        when(notifiedMovieRepository.countNotified()).thenReturn(10L);
        when(notifiedMovieRepository.countSkipped()).thenReturn(5L);

        PagedMoviesResponse response = service.getMoviesPage(-3, 500, "notified", "  100% Pure_Action!  ", "rating", "asc");

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(notifiedMovieRepository).searchMovies(eq("NOTIFIED"), eq("100!% Pure!_Action!!"), pageableCaptor.capture());

        Pageable used = pageableCaptor.getValue();
        assertEquals(0, used.getPageNumber());
        assertEquals(100, used.getPageSize());
        Sort.Order ratingOrder = used.getSort().getOrderFor("rating");
        Sort.Order idOrder = used.getSort().getOrderFor("movieId");
        assertEquals(Sort.Direction.ASC, ratingOrder != null ? ratingOrder.getDirection() : null);
        assertEquals(Sort.NullHandling.NULLS_LAST, ratingOrder != null ? ratingOrder.getNullHandling() : null);
        assertEquals(Sort.Direction.DESC, idOrder != null ? idOrder.getDirection() : null);

        assertEquals(1, response.items().size());
        assertEquals(77, response.items().getFirst().movieId());
        assertEquals(10L, response.totalNotified());
        assertEquals(5L, response.totalSkipped());
    }

    @Test
    void getMoviesPageRejectsInvalidStatusAndSortBy() {
        assertThrows(IllegalArgumentException.class,
            () -> service.getMoviesPage(0, 25, "INVALID", "", "notifiedAt", "desc"));
        assertThrows(IllegalArgumentException.class,
            () -> service.getMoviesPage(0, 25, "ALL", "", "dropTable", "desc"));
    }
}
