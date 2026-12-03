package ar.com.martinrevert.movienotifier.dto;

import ar.com.martinrevert.movienotifier.model.MulticastDelivery;

import java.time.LocalDateTime;

public record LastMulticastResponse(
    Long id,
    Integer movieId,
    String movieTitle,
    String posterUrl,
    Double rating,
    String genres,
    String country,
    LocalDateTime sentAt,
    int totalTargets,
    int successCount,
    int failureCount,
    int invalidTokensRemoved,
    int batchCount,
    long durationMs,
    String status,
    String errorSummary
) {
    public static LastMulticastResponse from(MulticastDelivery delivery) {
        return new LastMulticastResponse(
            delivery.getId(),
            delivery.getMovieId(),
            delivery.getMovieTitle(),
            delivery.getPosterUrl(),
            delivery.getRating(),
            delivery.getGenres(),
            delivery.getCountry(),
            delivery.getSentAt(),
            delivery.getTotalTargets(),
            delivery.getSuccessCount(),
            delivery.getFailureCount(),
            delivery.getInvalidTokensRemoved(),
            delivery.getBatchCount(),
            delivery.getDurationMs(),
            delivery.getStatus(),
            delivery.getErrorSummary()
        );
    }
}
