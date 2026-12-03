package ar.com.martinrevert.movienotifier.dto;

public record UpdateAppConfigRequest(
    Boolean pollingEnabled,
    Double minRating,
    String requiredLanguage,
    String apiBaseUrl,
    Long pollingIntervalMs,
    Integer recentDaysWindow,
    Boolean backfillEnabled,
    Integer backfillBatchSize,
    Long backfillIntervalMs,
    Boolean cleanupEnabled,
    Integer cleanupRetentionDays,
    Long cleanupIntervalMs,
    Integer logsBufferSize,
    Integer logsMaxSseClients,
    Long logsSseHeartbeatMs
) {
    public boolean isEmpty() {
        return pollingEnabled == null
            && minRating == null
            && requiredLanguage == null
            && apiBaseUrl == null
            && pollingIntervalMs == null
            && recentDaysWindow == null
            && backfillEnabled == null
            && backfillBatchSize == null
            && backfillIntervalMs == null
            && cleanupEnabled == null
            && cleanupRetentionDays == null
            && cleanupIntervalMs == null
            && logsBufferSize == null
            && logsMaxSseClients == null
            && logsSseHeartbeatMs == null;
    }
}
