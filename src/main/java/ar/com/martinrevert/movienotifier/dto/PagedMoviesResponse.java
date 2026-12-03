package ar.com.martinrevert.movienotifier.dto;

import java.util.List;

public record PagedMoviesResponse(
    List<MovieTableRowResponse> items,
    int page,
    int size,
    long totalElements,
    int totalPages,
    long totalNotified,
    long totalSkipped
) {
}
