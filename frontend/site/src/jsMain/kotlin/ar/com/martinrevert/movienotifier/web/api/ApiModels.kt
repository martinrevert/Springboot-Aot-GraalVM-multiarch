package ar.com.martinrevert.movienotifier.web.api

import kotlinx.serialization.Serializable

@Serializable
data class MinRatingConfigDto(
    val minRating: Double,
    val source: String = "DEFAULT",
    val updatedAt: String? = null
)

@Serializable
data class UpdateMinRatingRequestDto(
    val minRating: Double
)

@Serializable
data class PollingConfigDto(
    val enabled: Boolean = true,
    val minRating: Double = 6.5,
    val requiredLanguage: String = "en",
    val apiBaseUrl: String = "",
    val intervalMs: Long = 60_000L,
    val recentDaysWindow: Int = 15
)

@Serializable
data class BackfillConfigDto(
    val enabled: Boolean = true,
    val batchSize: Int = 15,
    val intervalMs: Long = 30_000L,
    val completed: Boolean = false
)

@Serializable
data class CleanupConfigDto(
    val enabled: Boolean = true,
    val retentionDays: Int = 30,
    val intervalMs: Long = 86_400_000L,
    val lastRunAt: String? = null,
    val lastDeletedCount: Int = 0
)

@Serializable
data class LogsConfigDto(
    val bufferSize: Int = 400,
    val maxSseClients: Int = 10,
    val sseHeartbeatMs: Long = 20_000L
)

@Serializable
data class BootstrapConfigDto(
    val appVersion: String = "dev",
    val serverPort: Int = 10000,
    val apiConnectTimeoutMs: Long = 10_000L,
    val apiReadTimeoutMs: Long = 15_000L,
    val corsAllowedOrigins: String = "",
    val schedulingPoolSize: Int = 4,
    val hikariMaxPoolSize: Int = 3,
    val hikariMinIdle: Int = 1,
    val backfillInitialDelayMs: Long = 5_000L,
    val cleanupInitialDelayMs: Long = 60_000L
)

@Serializable
data class SettingMetaDto(
    val source: String = "DEFAULT",
    val defaultValue: String = "",
    val updatedAt: String? = null
)

@Serializable
data class AppConfigDto(
    val polling: PollingConfigDto = PollingConfigDto(),
    val backfill: BackfillConfigDto = BackfillConfigDto(),
    val cleanup: CleanupConfigDto = CleanupConfigDto(),
    val logs: LogsConfigDto = LogsConfigDto(),
    val bootstrap: BootstrapConfigDto = BootstrapConfigDto(),
    val metadata: Map<String, SettingMetaDto> = emptyMap()
)

@Serializable
data class UpdateAppConfigRequestDto(
    val pollingEnabled: Boolean? = null,
    val minRating: Double? = null,
    val requiredLanguage: String? = null,
    val apiBaseUrl: String? = null,
    val pollingIntervalMs: Long? = null,
    val recentDaysWindow: Int? = null,
    val backfillEnabled: Boolean? = null,
    val backfillBatchSize: Int? = null,
    val backfillIntervalMs: Long? = null,
    val cleanupEnabled: Boolean? = null,
    val cleanupRetentionDays: Int? = null,
    val cleanupIntervalMs: Long? = null,
    val logsBufferSize: Int? = null,
    val logsMaxSseClients: Int? = null,
    val logsSseHeartbeatMs: Long? = null
)

@Serializable
data class PollingStatusDto(
    val enabled: Boolean = true,
    val apiBaseUrl: String = "",
    val intervalMs: Long = 60000L,
    val lastPollAt: String? = null,
    val lastStatus: String = "IDLE",
    val lastCheckedCount: Int = 0,
    val lastUnseenCount: Int = 0,
    val lastNotifiedCount: Int = 0,
    val lastDurationMs: Long = 0L,
    val lastError: String? = null
)

@Serializable
data class LastMulticastDto(
    val id: Long? = null,
    val movieId: Int? = null,
    val movieTitle: String,
    val posterUrl: String? = null,
    val rating: Double? = null,
    val genres: String? = null,
    val country: String? = null,
    val sentAt: String? = null,
    val totalTargets: Int = 0,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val invalidTokensRemoved: Int = 0,
    val batchCount: Int = 0,
    val durationMs: Long = 0L,
    val status: String = "SUCCESS",
    val errorSummary: String? = null
)

@Serializable
data class DashboardSummaryDto(
    val status: String = "UP",
    val version: String = "dev",
    val startedAt: String? = null,
    val uptimeSeconds: Long = 0L,
    val subscriberCount: Long = 0L,
    val totalMoviesCount: Long = 0L,
    val notifiedMoviesCount: Long = 0L,
    val skippedMoviesCount: Long = 0L,
    val ratingConfig: MinRatingConfigDto = MinRatingConfigDto(6.5),
    val polling: PollingStatusDto = PollingStatusDto(),
    val lastMulticast: LastMulticastDto? = null
)

@Serializable
data class LogEntryDto(
    val seq: Long,
    val timestamp: String = "",
    val level: String = "INFO",
    val logger: String = "",
    val thread: String = "",
    val message: String = ""
)

@Serializable
data class MovieTableRowDto(
    val movieId: Int,
    val title: String,
    val notifiedAt: String? = null,
    val notified: Boolean = true,
    val rating: Double? = null,
    val language: String? = null,
    val genres: String? = null,
    val movieYear: Int? = null,
    val posterUrl: String? = null
)

@Serializable
data class PagedMoviesDto(
    val items: List<MovieTableRowDto> = emptyList(),
    val page: Int = 0,
    val size: Int = 25,
    val totalElements: Long = 0L,
    val totalPages: Int = 0,
    val totalNotified: Long = 0L,
    val totalSkipped: Long = 0L
)

@Serializable
data class ApiErrorDto(
    val status: Int = 0,
    val error: String = "",
    val message: String = ""
)
