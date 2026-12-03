package ar.com.martinrevert.movienotifier.dto;

import java.time.Instant;

public record DashboardSummaryResponse(
    String status,
    String version,
    Instant startedAt,
    long uptimeSeconds,
    long subscriberCount,
    long totalMoviesCount,
    long notifiedMoviesCount,
    long skippedMoviesCount,
    MinRatingConfigResponse ratingConfig,
    PollingStatus polling,
    LastMulticastResponse lastMulticast
) {
    public record PollingStatus(
        boolean enabled,
        String apiBaseUrl,
        long intervalMs,
        Instant lastPollAt,
        String lastStatus,
        int lastCheckedCount,
        int lastUnseenCount,
        int lastNotifiedCount,
        long lastDurationMs,
        String lastError
    ) {
        public PollingStatus(
            String apiBaseUrl,
            long intervalMs,
            Instant lastPollAt,
            String lastStatus,
            int lastCheckedCount,
            int lastUnseenCount,
            int lastNotifiedCount,
            long lastDurationMs,
            String lastError
        ) {
            this(true, apiBaseUrl, intervalMs, lastPollAt, lastStatus, lastCheckedCount, lastUnseenCount, lastNotifiedCount, lastDurationMs, lastError);
        }
    }
}
