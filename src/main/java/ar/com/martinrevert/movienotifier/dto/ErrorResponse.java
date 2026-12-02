package ar.com.martinrevert.movienotifier.dto;

import java.time.Instant;

public record ErrorResponse(
    int status,
    String error,
    String message,
    Instant timestamp
) {
}
