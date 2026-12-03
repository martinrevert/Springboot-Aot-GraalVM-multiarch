package ar.com.martinrevert.movienotifier.dto;

import java.time.LocalDateTime;

public record MinRatingConfigResponse(
    double minRating,
    String source,
    LocalDateTime updatedAt
) {
}
