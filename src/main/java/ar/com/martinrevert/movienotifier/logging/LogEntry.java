package ar.com.martinrevert.movienotifier.logging;

import java.time.Instant;

public record LogEntry(
    long seq,
    Instant timestamp,
    String level,
    String logger,
    String thread,
    String message
) {
}
