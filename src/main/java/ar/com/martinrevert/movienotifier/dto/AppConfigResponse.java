package ar.com.martinrevert.movienotifier.dto;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;

public record AppConfigResponse(
    PollingConfig polling,
    BackfillConfig backfill,
    CleanupConfig cleanup,
    LogsConfig logs,
    BootstrapConfig bootstrap,
    Map<String, SettingMeta> metadata
) {
    public record PollingConfig(
        boolean enabled,
        double minRating,
        String requiredLanguage,
        String apiBaseUrl,
        long intervalMs,
        int recentDaysWindow
    ) {
    }

    public record BackfillConfig(
        boolean enabled,
        int batchSize,
        long intervalMs,
        boolean completed
    ) {
    }

    public record CleanupConfig(
        boolean enabled,
        int retentionDays,
        long intervalMs,
        Instant lastRunAt,
        int lastDeletedCount
    ) {
    }

    public record LogsConfig(
        int bufferSize,
        int maxSseClients,
        long sseHeartbeatMs
    ) {
    }

    public record BootstrapConfig(
        String appVersion,
        int serverPort,
        long apiConnectTimeoutMs,
        long apiReadTimeoutMs,
        String corsAllowedOrigins,
        int schedulingPoolSize,
        int hikariMaxPoolSize,
        int hikariMinIdle,
        long backfillInitialDelayMs,
        long cleanupInitialDelayMs
    ) {
    }

    public record SettingMeta(
        String source,
        String defaultValue,
        LocalDateTime updatedAt
    ) {
    }
}
