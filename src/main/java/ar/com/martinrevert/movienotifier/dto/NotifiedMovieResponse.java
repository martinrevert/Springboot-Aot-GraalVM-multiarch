package ar.com.martinrevert.movienotifier.dto;

import ar.com.martinrevert.movienotifier.model.NotifiedMovie;

import java.time.LocalDateTime;

public record NotifiedMovieResponse(
    Integer movieId,
    String title,
    LocalDateTime notifiedAt
) {
    /**
     * Maps a {@link NotifiedMovie} entity to its public REST DTO.
     *
     * @param movie persisted movie entity
     * @return response DTO
     */
    public static NotifiedMovieResponse from(NotifiedMovie movie) {
        return new NotifiedMovieResponse(
            movie.getMovieId(),
            movie.getTitle(),
            movie.getNotifiedAt()
        );
    }
}
