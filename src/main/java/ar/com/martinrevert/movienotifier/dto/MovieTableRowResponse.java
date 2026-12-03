package ar.com.martinrevert.movienotifier.dto;

import ar.com.martinrevert.movienotifier.model.NotifiedMovie;

import java.time.LocalDateTime;

public record MovieTableRowResponse(
    Integer movieId,
    String title,
    LocalDateTime notifiedAt,
    boolean notified,
    Double rating,
    String language,
    String genres,
    Integer movieYear,
    String posterUrl
) {
    public static MovieTableRowResponse from(NotifiedMovie movie) {
        return new MovieTableRowResponse(
            movie.getMovieId(),
            movie.getTitle(),
            movie.getNotifiedAt(),
            movie.isNotified(),
            movie.getRating(),
            movie.getLanguage(),
            movie.getGenres(),
            movie.getMovieYear(),
            movie.getPosterUrl()
        );
    }
}
