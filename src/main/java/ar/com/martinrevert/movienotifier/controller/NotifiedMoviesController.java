package ar.com.martinrevert.movienotifier.controller;

import ar.com.martinrevert.movienotifier.dto.NotifiedMovieResponse;
import ar.com.martinrevert.movienotifier.service.NotifiedMoviesService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/movies")
public class NotifiedMoviesController {

    private final NotifiedMoviesService notifiedMoviesService;

    /**
     * Creates the controller.
     *
     * @param notifiedMoviesService service providing recently notified movies
     */
    public NotifiedMoviesController(NotifiedMoviesService notifiedMoviesService) {
        this.notifiedMoviesService = notifiedMoviesService;
    }

    /**
     * Returns a JSON list of all movies notified within the configured look-back window, ordered from
     * most-recently notified to oldest.
     *
     * @return {@code 200 OK} with the list (may be empty when no movies were notified recently)
     */
    @GetMapping("/recent")
    public ResponseEntity<List<NotifiedMovieResponse>> recentMovies() {
        List<NotifiedMovieResponse> movies = notifiedMoviesService.getRecentlyNotifiedMovies().stream()
            .map(NotifiedMovieResponse::from)
            .toList();
        return ResponseEntity.ok(movies);
    }
}
