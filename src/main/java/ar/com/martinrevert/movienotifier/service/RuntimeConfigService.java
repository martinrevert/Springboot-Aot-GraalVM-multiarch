package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.dto.AppConfigResponse;
import ar.com.martinrevert.movienotifier.dto.MinRatingConfigResponse;
import ar.com.martinrevert.movienotifier.dto.UpdateAppConfigRequest;
import ar.com.martinrevert.movienotifier.model.AppSetting;
import ar.com.martinrevert.movienotifier.repository.AppSettingRepository;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.regex.Pattern;

@Service
public class RuntimeConfigService {

    private static final Logger logger = LoggerFactory.getLogger(RuntimeConfigService.class);

    public static final String MIN_RATING_KEY = "min_rating";
    public static final String POLLING_ENABLED_KEY = "polling_enabled";
    public static final String REQUIRED_LANGUAGE_KEY = "required_language";
    public static final String API_BASE_URL_KEY = "api_base_url";
    public static final String POLLING_INTERVAL_MS_KEY = "polling_interval_ms";
    public static final String RECENT_DAYS_WINDOW_KEY = "recent_days_window";
    public static final String BACKFILL_ENABLED_KEY = "backfill_enabled";
    public static final String BACKFILL_BATCH_SIZE_KEY = "backfill_batch_size";
    public static final String BACKFILL_INTERVAL_MS_KEY = "backfill_interval_ms";
    public static final String CLEANUP_ENABLED_KEY = "cleanup_enabled";
    public static final String CLEANUP_RETENTION_DAYS_KEY = "cleanup_retention_days";
    public static final String CLEANUP_INTERVAL_MS_KEY = "cleanup_interval_ms";
    public static final String LOGS_BUFFER_SIZE_KEY = "logs_buffer_size";
    public static final String LOGS_MAX_SSE_CLIENTS_KEY = "logs_max_sse_clients";
    public static final String LOGS_SSE_HEARTBEAT_MS_KEY = "logs_sse_heartbeat_ms";

    public static final String SOURCE_DATABASE = "DATABASE";
    public static final String SOURCE_DEFAULT = "DEFAULT";
    public static final String ANY_LANGUAGE = "ALL";

    public static final double MIN_ALLOWED_RATING = 0.0;
    public static final double MAX_ALLOWED_RATING = 10.0;
    public static final long MIN_POLLING_INTERVAL_MS = 10_000L;
    public static final long MAX_POLLING_INTERVAL_MS = 3_600_000L;
    public static final int MIN_RECENT_DAYS_WINDOW = 1;
    public static final int MAX_RECENT_DAYS_WINDOW = 365;
    public static final int MIN_BACKFILL_BATCH_SIZE = 1;
    public static final int MAX_BACKFILL_BATCH_SIZE = 50;
    public static final long MIN_BACKFILL_INTERVAL_MS = 5_000L;
    public static final long MAX_BACKFILL_INTERVAL_MS = 3_600_000L;
    public static final int MIN_CLEANUP_RETENTION_DAYS = 7;
    public static final int MAX_CLEANUP_RETENTION_DAYS = 3_650;
    public static final long MIN_CLEANUP_INTERVAL_MS = 3_600_000L;       // 1 hour
    public static final long MAX_CLEANUP_INTERVAL_MS = 2_592_000_000L;   // 30 days
    public static final int MIN_LOGS_BUFFER_SIZE = 50;
    public static final int MAX_LOGS_BUFFER_SIZE = 2_000;
    public static final int MIN_LOGS_MAX_SSE_CLIENTS = 1;
    public static final int MAX_LOGS_MAX_SSE_CLIENTS = 50;
    public static final long MIN_LOGS_SSE_HEARTBEAT_MS = 1_000L;
    public static final long MAX_LOGS_SSE_HEARTBEAT_MS = 120_000L;

    private static final String DEFAULT_API_BASE_URL = "https://movies-api.accel.li/api/v2/";
    private static final Pattern LANGUAGE_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{1,16}$");

    private final AppSettingRepository appSettingRepository;
    private final TransactionTemplate transactionTemplate;
    private final Defaults defaults;
    private final AppConfigResponse.BootstrapConfig bootstrapConfig;
    private final Clock clock;
    private final AtomicReference<ConfigSnapshot> cachedSnapshot = new AtomicReference<>();
    private final ReentrantLock updateLock = new ReentrantLock();
    private final CopyOnWriteArrayList<Consumer<ConfigChangeEvent>> changeListeners = new CopyOnWriteArrayList<>();

    @Autowired
    public RuntimeConfigService(
        AppSettingRepository appSettingRepository,
        ObjectProvider<TransactionTemplate> transactionTemplateProvider,
        @Value("${movie.polling.enabled:true}") boolean defaultPollingEnabled,
        @Value("${movie.polling.min-rating:6.5}") double defaultMinRating,
        @Value("${movie.polling.required-language:en}") String defaultRequiredLanguage,
        @Value("${movie.api.base-url:https://movies-api.accel.li/api/v2/}") String defaultApiBaseUrl,
        @Value("${movie.polling.fixed-delay-ms:${movie.polling.fixed-rate-ms:60000}}") long defaultPollingIntervalMs,
        @Value("${movie.recent.days-window:15}") int defaultRecentDaysWindow,
        @Value("${movie.backfill.enabled:true}") boolean defaultBackfillEnabled,
        @Value("${movie.backfill.batch-size:15}") int defaultBackfillBatchSize,
        @Value("${movie.backfill.fixed-delay-ms:30000}") long defaultBackfillIntervalMs,
        @Value("${movie.cleanup.enabled:true}") boolean defaultCleanupEnabled,
        @Value("${movie.cleanup.retention-days:30}") int defaultCleanupRetentionDays,
        @Value("${movie.cleanup.interval-ms:86400000}") long defaultCleanupIntervalMs,
        @Value("${movie.logs.buffer-size:400}") int defaultLogsBufferSize,
        @Value("${movie.logs.max-sse-clients:10}") int defaultLogsMaxSseClients,
        @Value("${movie.logs.sse-heartbeat-ms:20000}") long defaultLogsSseHeartbeatMs,
        @Value("${app.version:dev}") String appVersion,
        @Value("${server.port:10000}") int serverPort,
        @Value("${movie.api.connect-timeout-ms:10000}") long apiConnectTimeoutMs,
        @Value("${movie.api.read-timeout-ms:15000}") long apiReadTimeoutMs,
        @Value("${app.cors.allowed-origins:http://localhost:5000,http://127.0.0.1:5000}") String corsAllowedOrigins,
        @Value("${spring.task.scheduling.pool.size:4}") int schedulingPoolSize,
        @Value("${spring.datasource.hikari.maximum-pool-size:3}") int hikariMaxPoolSize,
        @Value("${spring.datasource.hikari.minimum-idle:1}") int hikariMinIdle,
        @Value("${movie.backfill.initial-delay-ms:5000}") long backfillInitialDelayMs,
        @Value("${movie.cleanup.initial-delay-ms:60000}") long cleanupInitialDelayMs,
        Clock clock
    ) {
        this(
            appSettingRepository,
            transactionTemplateProvider != null ? transactionTemplateProvider.getIfAvailable() : null,
            defaultPollingEnabled,
            defaultMinRating,
            defaultRequiredLanguage,
            defaultApiBaseUrl,
            defaultPollingIntervalMs,
            defaultRecentDaysWindow,
            defaultBackfillEnabled,
            defaultBackfillBatchSize,
            defaultBackfillIntervalMs,
            defaultCleanupEnabled,
            defaultCleanupRetentionDays,
            defaultCleanupIntervalMs,
            defaultLogsBufferSize,
            defaultLogsMaxSseClients,
            defaultLogsSseHeartbeatMs,
            appVersion,
            serverPort,
            apiConnectTimeoutMs,
            apiReadTimeoutMs,
            corsAllowedOrigins,
            schedulingPoolSize,
            hikariMaxPoolSize,
            hikariMinIdle,
            backfillInitialDelayMs,
            cleanupInitialDelayMs,
            clock
        );
    }

    private RuntimeConfigService(
        AppSettingRepository appSettingRepository,
        TransactionTemplate transactionTemplate,
        boolean defaultPollingEnabled,
        double defaultMinRating,
        String defaultRequiredLanguage,
        String defaultApiBaseUrl,
        long defaultPollingIntervalMs,
        int defaultRecentDaysWindow,
        boolean defaultBackfillEnabled,
        int defaultBackfillBatchSize,
        long defaultBackfillIntervalMs,
        boolean defaultCleanupEnabled,
        int defaultCleanupRetentionDays,
        long defaultCleanupIntervalMs,
        int defaultLogsBufferSize,
        int defaultLogsMaxSseClients,
        long defaultLogsSseHeartbeatMs,
        String appVersion,
        int serverPort,
        long apiConnectTimeoutMs,
        long apiReadTimeoutMs,
        String corsAllowedOrigins,
        int schedulingPoolSize,
        int hikariMaxPoolSize,
        int hikariMinIdle,
        long backfillInitialDelayMs,
        long cleanupInitialDelayMs,
        Clock clock
    ) {
        this.appSettingRepository = appSettingRepository;
        this.transactionTemplate = transactionTemplate;
        this.defaults = new Defaults(
            defaultPollingEnabled,
            roundToOneDecimal(Math.clamp(defaultMinRating, MIN_ALLOWED_RATING, MAX_ALLOWED_RATING)),
            normalizeLanguageDefault(defaultRequiredLanguage),
            normalizeBaseUrlDefault(defaultApiBaseUrl),
            Math.clamp(defaultPollingIntervalMs, MIN_POLLING_INTERVAL_MS, MAX_POLLING_INTERVAL_MS),
            Math.clamp(defaultRecentDaysWindow, MIN_RECENT_DAYS_WINDOW, MAX_RECENT_DAYS_WINDOW),
            defaultBackfillEnabled,
            Math.clamp(defaultBackfillBatchSize, MIN_BACKFILL_BATCH_SIZE, MAX_BACKFILL_BATCH_SIZE),
            Math.clamp(defaultBackfillIntervalMs, MIN_BACKFILL_INTERVAL_MS, MAX_BACKFILL_INTERVAL_MS),
            defaultCleanupEnabled,
            Math.clamp(defaultCleanupRetentionDays, MIN_CLEANUP_RETENTION_DAYS, MAX_CLEANUP_RETENTION_DAYS),
            Math.clamp(defaultCleanupIntervalMs, MIN_CLEANUP_INTERVAL_MS, MAX_CLEANUP_INTERVAL_MS),
            Math.clamp(defaultLogsBufferSize, MIN_LOGS_BUFFER_SIZE, MAX_LOGS_BUFFER_SIZE),
            Math.clamp(defaultLogsMaxSseClients, MIN_LOGS_MAX_SSE_CLIENTS, MAX_LOGS_MAX_SSE_CLIENTS),
            Math.clamp(defaultLogsSseHeartbeatMs, MIN_LOGS_SSE_HEARTBEAT_MS, MAX_LOGS_SSE_HEARTBEAT_MS)
        );
        this.bootstrapConfig = new AppConfigResponse.BootstrapConfig(
            appVersion,
            serverPort,
            apiConnectTimeoutMs,
            apiReadTimeoutMs,
            corsAllowedOrigins,
            schedulingPoolSize,
            hikariMaxPoolSize,
            hikariMinIdle,
            Math.max(0L, backfillInitialDelayMs),
            Math.max(0L, cleanupInitialDelayMs)
        );
        this.clock = clock;
    }

    public RuntimeConfigService(AppSettingRepository appSettingRepository, double defaultMinRating, Clock clock) {
        this(
            appSettingRepository,
            (TransactionTemplate) null,
            true,
            defaultMinRating,
            "en",
            DEFAULT_API_BASE_URL,
            60_000L,
            15,
            true,
            15,
            30_000L,
            true,
            30,
            86_400_000L,
            400,
            10,
            20_000L,
            "dev",
            10000,
            10_000L,
            15_000L,
            "http://localhost:5000,http://127.0.0.1:5000",
            4,
            3,
            1,
            5_000L,
            60_000L,
            clock
        );
    }

    public RuntimeConfigService(AppSettingRepository appSettingRepository, double defaultMinRating) {
        this(appSettingRepository, defaultMinRating, Clock.systemUTC());
    }

    @PostConstruct
    void init() {
        loadFromDatabaseOrDefaults();
    }

    public void addChangeListener(Consumer<ConfigChangeEvent> listener) {
        if (listener != null) {
            changeListeners.add(listener);
        }
    }

    public double getDefaultMinRating() {
        return defaults.minRating();
    }

    public String getDefaultRequiredLanguage() {
        return defaults.requiredLanguage();
    }

    public long getBackfillInitialDelayMs() {
        return bootstrapConfig.backfillInitialDelayMs();
    }

    public long getCleanupInitialDelayMs() {
        return bootstrapConfig.cleanupInitialDelayMs();
    }

    public boolean isPollingEnabled() {
        return getSnapshot().pollingEnabled();
    }

    public double getMinRating() {
        return getSnapshot().minRating();
    }

    public String getRequiredLanguage() {
        return getSnapshot().requiredLanguage();
    }

    public String getApiBaseUrl() {
        return getSnapshot().apiBaseUrl();
    }

    public long getPollingIntervalMs() {
        return getSnapshot().pollingIntervalMs();
    }

    public int getRecentDaysWindow() {
        return getSnapshot().recentDaysWindow();
    }

    public boolean isBackfillEnabled() {
        return getSnapshot().backfillEnabled();
    }

    public int getBackfillBatchSize() {
        return getSnapshot().backfillBatchSize();
    }

    public long getBackfillIntervalMs() {
        return getSnapshot().backfillIntervalMs();
    }

    public boolean isCleanupEnabled() {
        return getSnapshot().cleanupEnabled();
    }

    public int getCleanupRetentionDays() {
        return getSnapshot().cleanupRetentionDays();
    }

    public long getCleanupIntervalMs() {
        return getSnapshot().cleanupIntervalMs();
    }

    public int getLogsBufferSize() {
        return getSnapshot().logsBufferSize();
    }

    public int getLogsMaxSseClients() {
        return getSnapshot().logsMaxSseClients();
    }

    public long getLogsSseHeartbeatMs() {
        return getSnapshot().logsSseHeartbeatMs();
    }

    public MinRatingConfigResponse getMinRatingConfig() {
        ConfigSnapshot snap = getSnapshot();
        AppConfigResponse.SettingMeta meta = snap.metadata().get(MIN_RATING_KEY);
        return new MinRatingConfigResponse(
            snap.minRating(),
            meta != null ? meta.source() : SOURCE_DEFAULT,
            meta != null ? meta.updatedAt() : null
        );
    }

    public AppConfigResponse getAppConfig(boolean backfillCompleted) {
        return toResponse(getSnapshot(), backfillCompleted);
    }

    public MinRatingConfigResponse updateMinRating(Double newMinRating) {
        double validated = validateMinRating(newMinRating);
        AppConfigResponse updated = updateAppConfig(
            new UpdateAppConfigRequest(
                null, validated, null, null, null, null,
                null, null, null,
                null, null, null,
                null, null, null
            ),
            false
        );
        AppConfigResponse.SettingMeta meta = updated.metadata().get(MIN_RATING_KEY);
        return new MinRatingConfigResponse(
            updated.polling().minRating(),
            meta != null ? meta.source() : SOURCE_DATABASE,
            meta != null ? meta.updatedAt() : null
        );
    }

    public AppConfigResponse updateAppConfig(UpdateAppConfigRequest request, boolean backfillCompleted) {
        if (request == null || request.isEmpty()) {
            throw new IllegalArgumentException("At least one configuration setting must be provided");
        }

        // Validate all requested fields up front before mutating DB or cache.
        Double validatedRating = request.minRating() != null ? validateMinRating(request.minRating()) : null;
        String validatedLang = request.requiredLanguage() != null ? validateLanguage(request.requiredLanguage()) : null;
        String validatedUrl = request.apiBaseUrl() != null ? validateApiBaseUrl(request.apiBaseUrl()) : null;
        Long validatedPollingInterval = request.pollingIntervalMs() != null
            ? validateRange(request.pollingIntervalMs(), MIN_POLLING_INTERVAL_MS, MAX_POLLING_INTERVAL_MS, "pollingIntervalMs")
            : null;
        Integer validatedRecentDays = request.recentDaysWindow() != null
            ? validateRange(request.recentDaysWindow(), MIN_RECENT_DAYS_WINDOW, MAX_RECENT_DAYS_WINDOW, "recentDaysWindow")
            : null;
        Integer validatedBatchSize = request.backfillBatchSize() != null
            ? validateRange(request.backfillBatchSize(), MIN_BACKFILL_BATCH_SIZE, MAX_BACKFILL_BATCH_SIZE, "backfillBatchSize")
            : null;
        Long validatedBackfillInterval = request.backfillIntervalMs() != null
            ? validateRange(request.backfillIntervalMs(), MIN_BACKFILL_INTERVAL_MS, MAX_BACKFILL_INTERVAL_MS, "backfillIntervalMs")
            : null;
        Integer validatedRetentionDays = request.cleanupRetentionDays() != null
            ? validateRange(request.cleanupRetentionDays(), MIN_CLEANUP_RETENTION_DAYS, MAX_CLEANUP_RETENTION_DAYS, "cleanupRetentionDays")
            : null;
        Long validatedCleanupInterval = request.cleanupIntervalMs() != null
            ? validateRange(request.cleanupIntervalMs(), MIN_CLEANUP_INTERVAL_MS, MAX_CLEANUP_INTERVAL_MS, "cleanupIntervalMs")
            : null;
        Integer validatedBufferSize = request.logsBufferSize() != null
            ? validateRange(request.logsBufferSize(), MIN_LOGS_BUFFER_SIZE, MAX_LOGS_BUFFER_SIZE, "logsBufferSize")
            : null;
        Integer validatedMaxClients = request.logsMaxSseClients() != null
            ? validateRange(request.logsMaxSseClients(), MIN_LOGS_MAX_SSE_CLIENTS, MAX_LOGS_MAX_SSE_CLIENTS, "logsMaxSseClients")
            : null;
        Long validatedHeartbeat = request.logsSseHeartbeatMs() != null
            ? validateRange(request.logsSseHeartbeatMs(), MIN_LOGS_SSE_HEARTBEAT_MS, MAX_LOGS_SSE_HEARTBEAT_MS, "logsSseHeartbeatMs")
            : null;

        updateLock.lock();
        try {
            ConfigSnapshot previous = getSnapshot();
            LocalDateTime now = LocalDateTime.now(clock);

            Map<String, AppSetting> overrides = new LinkedHashMap<>(previous.storedOverrides());
            List<AppSetting> toPersist = new ArrayList<>();

            if (request.pollingEnabled() != null) {
                putSetting(overrides, toPersist, POLLING_ENABLED_KEY, Boolean.toString(request.pollingEnabled()), now);
            }
            if (validatedRating != null) {
                putSetting(overrides, toPersist, MIN_RATING_KEY, String.format(Locale.US, "%.1f", validatedRating), now);
            }
            if (validatedLang != null) {
                putSetting(overrides, toPersist, REQUIRED_LANGUAGE_KEY, validatedLang, now);
            }
            if (validatedUrl != null) {
                putSetting(overrides, toPersist, API_BASE_URL_KEY, validatedUrl, now);
            }
            if (validatedPollingInterval != null) {
                putSetting(overrides, toPersist, POLLING_INTERVAL_MS_KEY, Long.toString(validatedPollingInterval), now);
            }
            if (validatedRecentDays != null) {
                putSetting(overrides, toPersist, RECENT_DAYS_WINDOW_KEY, Integer.toString(validatedRecentDays), now);
            }
            if (request.backfillEnabled() != null) {
                putSetting(overrides, toPersist, BACKFILL_ENABLED_KEY, Boolean.toString(request.backfillEnabled()), now);
            }
            if (validatedBatchSize != null) {
                putSetting(overrides, toPersist, BACKFILL_BATCH_SIZE_KEY, Integer.toString(validatedBatchSize), now);
            }
            if (validatedBackfillInterval != null) {
                putSetting(overrides, toPersist, BACKFILL_INTERVAL_MS_KEY, Long.toString(validatedBackfillInterval), now);
            }
            if (request.cleanupEnabled() != null) {
                putSetting(overrides, toPersist, CLEANUP_ENABLED_KEY, Boolean.toString(request.cleanupEnabled()), now);
            }
            if (validatedRetentionDays != null) {
                putSetting(overrides, toPersist, CLEANUP_RETENTION_DAYS_KEY, Integer.toString(validatedRetentionDays), now);
            }
            if (validatedCleanupInterval != null) {
                putSetting(overrides, toPersist, CLEANUP_INTERVAL_MS_KEY, Long.toString(validatedCleanupInterval), now);
            }
            if (validatedBufferSize != null) {
                putSetting(overrides, toPersist, LOGS_BUFFER_SIZE_KEY, Integer.toString(validatedBufferSize), now);
            }
            if (validatedMaxClients != null) {
                putSetting(overrides, toPersist, LOGS_MAX_SSE_CLIENTS_KEY, Integer.toString(validatedMaxClients), now);
            }
            if (validatedHeartbeat != null) {
                putSetting(overrides, toPersist, LOGS_SSE_HEARTBEAT_MS_KEY, Long.toString(validatedHeartbeat), now);
            }

            executeInTransaction(() -> appSettingRepository.saveAllAndFlush(toPersist));

            ConfigSnapshot updated = buildSnapshot(overrides);
            ConfigChangeEvent event = new ConfigChangeEvent(previous, updated);
            cachedSnapshot.set(updated);
            logUpdatedKeys(toPersist);
            notifyListeners(event);

            return toResponse(updated, backfillCompleted);
        } finally {
            updateLock.unlock();
        }
    }

    public AppConfigResponse resetToDefaults(boolean backfillCompleted) {
        updateLock.lock();
        try {
            ConfigSnapshot previous = getSnapshot();
            executeInTransaction(() -> {
                appSettingRepository.deleteAllInBatch();
                appSettingRepository.flush();
            });

            ConfigSnapshot reset = buildSnapshot(Map.of());
            ConfigChangeEvent event = new ConfigChangeEvent(previous, reset);
            cachedSnapshot.set(reset);
            logger.info("Reset all runtime configuration overrides back to defaults.");
            notifyListeners(event);

            return toResponse(reset, backfillCompleted);
        } finally {
            updateLock.unlock();
        }
    }

    public static boolean matchesLanguage(String movieLanguage, String requiredLanguage) {
        if (requiredLanguage == null || requiredLanguage.isBlank() || ANY_LANGUAGE.equalsIgnoreCase(requiredLanguage.trim())) {
            return true;
        }
        if (movieLanguage == null || movieLanguage.isBlank()) {
            return false;
        }
        return requiredLanguage.trim().equalsIgnoreCase(movieLanguage.trim());
    }

    private ConfigSnapshot getSnapshot() {
        ConfigSnapshot current = cachedSnapshot.get();
        if (current != null) {
            return current;
        }
        return loadFromDatabaseOrDefaults();
    }

    private ConfigSnapshot loadFromDatabaseOrDefaults() {
        updateLock.lock();
        try {
            ConfigSnapshot existing = cachedSnapshot.get();
            if (existing != null) {
                return existing;
            }
            List<AppSetting> all = appSettingRepository.findAll();
            Map<String, AppSetting> byKey = new LinkedHashMap<>();
            for (AppSetting setting : all) {
                if (setting != null && setting.getSettingKey() != null && setting.getSettingValue() != null) {
                    byKey.put(setting.getSettingKey(), setting);
                }
            }
            ConfigSnapshot resolved = buildSnapshot(byKey);
            cachedSnapshot.set(resolved);
            return resolved;
        } catch (RuntimeException ex) {
            logger.warn("Could not read runtime settings from app_settings, falling back to defaults: {}", ex.getMessage());
            // Do not cache transient DB failures so subsequent reads retry once the database recovers.
            return buildSnapshot(Map.of());
        } finally {
            updateLock.unlock();
        }
    }

    private void executeInTransaction(Runnable action) {
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(_ -> action.run());
        } else {
            action.run();
        }
    }

    private ConfigSnapshot buildSnapshot(Map<String, AppSetting> stored) {
        Map<String, AppConfigResponse.SettingMeta> meta = new LinkedHashMap<>();

        boolean pollingEnabled = parseBooleanSetting(stored, meta, POLLING_ENABLED_KEY, defaults.pollingEnabled());
        double minRating = parseRatingSetting(stored, meta, defaults.minRating());
        String requiredLanguage = parseLanguageSetting(stored, meta, defaults.requiredLanguage());
        String apiBaseUrl = parseUrlSetting(stored, meta, defaults.apiBaseUrl());
        long pollingIntervalMs = parseLongSetting(
            stored, meta, POLLING_INTERVAL_MS_KEY, defaults.pollingIntervalMs(), MIN_POLLING_INTERVAL_MS, MAX_POLLING_INTERVAL_MS
        );
        int recentDaysWindow = parseIntSetting(
            stored, meta, RECENT_DAYS_WINDOW_KEY, defaults.recentDaysWindow(), MIN_RECENT_DAYS_WINDOW, MAX_RECENT_DAYS_WINDOW
        );
        boolean backfillEnabled = parseBooleanSetting(stored, meta, BACKFILL_ENABLED_KEY, defaults.backfillEnabled());
        int backfillBatchSize = parseIntSetting(
            stored, meta, BACKFILL_BATCH_SIZE_KEY, defaults.backfillBatchSize(), MIN_BACKFILL_BATCH_SIZE, MAX_BACKFILL_BATCH_SIZE
        );
        long backfillIntervalMs = parseLongSetting(
            stored, meta, BACKFILL_INTERVAL_MS_KEY, defaults.backfillIntervalMs(), MIN_BACKFILL_INTERVAL_MS, MAX_BACKFILL_INTERVAL_MS
        );
        boolean cleanupEnabled = parseBooleanSetting(stored, meta, CLEANUP_ENABLED_KEY, defaults.cleanupEnabled());
        int cleanupRetentionDays = parseIntSetting(
            stored, meta, CLEANUP_RETENTION_DAYS_KEY, defaults.cleanupRetentionDays(), MIN_CLEANUP_RETENTION_DAYS, MAX_CLEANUP_RETENTION_DAYS
        );
        long cleanupIntervalMs = parseLongSetting(
            stored, meta, CLEANUP_INTERVAL_MS_KEY, defaults.cleanupIntervalMs(), MIN_CLEANUP_INTERVAL_MS, MAX_CLEANUP_INTERVAL_MS
        );
        int logsBufferSize = parseIntSetting(
            stored, meta, LOGS_BUFFER_SIZE_KEY, defaults.logsBufferSize(), MIN_LOGS_BUFFER_SIZE, MAX_LOGS_BUFFER_SIZE
        );
        int logsMaxSseClients = parseIntSetting(
            stored, meta, LOGS_MAX_SSE_CLIENTS_KEY, defaults.logsMaxSseClients(), MIN_LOGS_MAX_SSE_CLIENTS, MAX_LOGS_MAX_SSE_CLIENTS
        );
        long logsSseHeartbeatMs = parseLongSetting(
            stored, meta, LOGS_SSE_HEARTBEAT_MS_KEY, defaults.logsSseHeartbeatMs(), MIN_LOGS_SSE_HEARTBEAT_MS, MAX_LOGS_SSE_HEARTBEAT_MS
        );

        return new ConfigSnapshot(
            pollingEnabled,
            minRating,
            requiredLanguage,
            apiBaseUrl,
            pollingIntervalMs,
            recentDaysWindow,
            backfillEnabled,
            backfillBatchSize,
            backfillIntervalMs,
            cleanupEnabled,
            cleanupRetentionDays,
            cleanupIntervalMs,
            logsBufferSize,
            logsMaxSseClients,
            logsSseHeartbeatMs,
            Map.copyOf(stored),
            Map.copyOf(meta)
        );
    }

    private AppConfigResponse toResponse(ConfigSnapshot snap, boolean backfillCompleted) {
        return new AppConfigResponse(
            new AppConfigResponse.PollingConfig(
                snap.pollingEnabled(),
                snap.minRating(),
                snap.requiredLanguage(),
                snap.apiBaseUrl(),
                snap.pollingIntervalMs(),
                snap.recentDaysWindow()
            ),
            new AppConfigResponse.BackfillConfig(
                snap.backfillEnabled(),
                snap.backfillBatchSize(),
                snap.backfillIntervalMs(),
                backfillCompleted
            ),
            new AppConfigResponse.CleanupConfig(
                snap.cleanupEnabled(),
                snap.cleanupRetentionDays(),
                snap.cleanupIntervalMs(),
                null,
                0
            ),
            new AppConfigResponse.LogsConfig(
                snap.logsBufferSize(),
                snap.logsMaxSseClients(),
                snap.logsSseHeartbeatMs()
            ),
            bootstrapConfig,
            snap.metadata()
        );
    }

    private void putSetting(Map<String, AppSetting> overrides, List<AppSetting> toPersist, String key, String value, LocalDateTime now) {
        AppSetting setting = new AppSetting(key, value, now);
        overrides.put(key, setting);
        toPersist.add(setting);
    }

    private void logUpdatedKeys(List<AppSetting> persisted) {
        String summary = persisted.stream()
            .map(s -> s.getSettingKey() + "=" + s.getSettingValue())
            .reduce((a, b) -> a + ", " + b)
            .orElse("");
        logger.info("Updated runtime configuration: {}", summary);
    }

    private void notifyListeners(ConfigChangeEvent event) {
        for (Consumer<ConfigChangeEvent> listener : changeListeners) {
            try {
                listener.accept(event);
            } catch (RuntimeException ex) {
                logger.warn("Runtime config change listener failed: {}", ex.getMessage());
            }
        }
    }

    private boolean parseBooleanSetting(
        Map<String, AppSetting> stored,
        Map<String, AppConfigResponse.SettingMeta> meta,
        String key,
        boolean defaultVal
    ) {
        String defaultStr = Boolean.toString(defaultVal);
        AppSetting setting = stored.get(key);
        if (setting != null && setting.getSettingValue() != null) {
            String raw = setting.getSettingValue().trim().toLowerCase(Locale.ROOT);
            if ("true".equals(raw) || "false".equals(raw)) {
                meta.put(key, new AppConfigResponse.SettingMeta(SOURCE_DATABASE, defaultStr, setting.getUpdatedAt()));
                return Boolean.parseBoolean(raw);
            }
            logger.warn("Invalid stored boolean '{}' for '{}', falling back to default {}", raw, key, defaultVal);
        }
        meta.put(key, new AppConfigResponse.SettingMeta(SOURCE_DEFAULT, defaultStr, null));
        return defaultVal;
    }

    private double parseRatingSetting(
        Map<String, AppSetting> stored,
        Map<String, AppConfigResponse.SettingMeta> meta,
        double defaultVal
    ) {
        String defaultStr = String.format(Locale.US, "%.1f", defaultVal);
        AppSetting setting = stored.get(MIN_RATING_KEY);
        if (setting != null && setting.getSettingValue() != null) {
            try {
                double parsed = Double.parseDouble(setting.getSettingValue().trim());
                if (Double.isFinite(parsed) && parsed >= MIN_ALLOWED_RATING && parsed <= MAX_ALLOWED_RATING) {
                    meta.put(MIN_RATING_KEY, new AppConfigResponse.SettingMeta(SOURCE_DATABASE, defaultStr, setting.getUpdatedAt()));
                    return roundToOneDecimal(parsed);
                }
            } catch (NumberFormatException ignored) {
                // Fall through to default
            }
            logger.warn("Invalid stored value '{}' for '{}', falling back to default {}", setting.getSettingValue(), MIN_RATING_KEY, defaultVal);
        }
        meta.put(MIN_RATING_KEY, new AppConfigResponse.SettingMeta(SOURCE_DEFAULT, defaultStr, null));
        return defaultVal;
    }

    private String parseLanguageSetting(
        Map<String, AppSetting> stored,
        Map<String, AppConfigResponse.SettingMeta> meta,
        String defaultVal
    ) {
        AppSetting setting = stored.get(REQUIRED_LANGUAGE_KEY);
        if (setting != null && setting.getSettingValue() != null) {
            try {
                String normalized = validateLanguage(setting.getSettingValue());
                meta.put(REQUIRED_LANGUAGE_KEY, new AppConfigResponse.SettingMeta(SOURCE_DATABASE, defaultVal, setting.getUpdatedAt()));
                return normalized;
            } catch (IllegalArgumentException ignored) {
                logger.warn("Invalid stored language '{}' for '{}', falling back to default {}", setting.getSettingValue(), REQUIRED_LANGUAGE_KEY, defaultVal);
            }
        }
        meta.put(REQUIRED_LANGUAGE_KEY, new AppConfigResponse.SettingMeta(SOURCE_DEFAULT, defaultVal, null));
        return defaultVal;
    }

    private String parseUrlSetting(
        Map<String, AppSetting> stored,
        Map<String, AppConfigResponse.SettingMeta> meta,
        String defaultVal
    ) {
        AppSetting setting = stored.get(API_BASE_URL_KEY);
        if (setting != null && setting.getSettingValue() != null) {
            try {
                String normalized = validateApiBaseUrl(setting.getSettingValue());
                meta.put(API_BASE_URL_KEY, new AppConfigResponse.SettingMeta(SOURCE_DATABASE, defaultVal, setting.getUpdatedAt()));
                return normalized;
            } catch (IllegalArgumentException ignored) {
                logger.warn("Invalid stored URL '{}' for '{}', falling back to default {}", setting.getSettingValue(), API_BASE_URL_KEY, defaultVal);
            }
        }
        meta.put(API_BASE_URL_KEY, new AppConfigResponse.SettingMeta(SOURCE_DEFAULT, defaultVal, null));
        return defaultVal;
    }

    private int parseIntSetting(
        Map<String, AppSetting> stored,
        Map<String, AppConfigResponse.SettingMeta> meta,
        String key,
        int defaultVal,
        int min,
        int max
    ) {
        String defaultStr = Integer.toString(defaultVal);
        AppSetting setting = stored.get(key);
        if (setting != null && setting.getSettingValue() != null) {
            try {
                int parsed = Integer.parseInt(setting.getSettingValue().trim());
                if (parsed >= min && parsed <= max) {
                    meta.put(key, new AppConfigResponse.SettingMeta(SOURCE_DATABASE, defaultStr, setting.getUpdatedAt()));
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                // Fall through
            }
            logger.warn("Invalid stored int '{}' for '{}', falling back to default {}", setting.getSettingValue(), key, defaultVal);
        }
        meta.put(key, new AppConfigResponse.SettingMeta(SOURCE_DEFAULT, defaultStr, null));
        return defaultVal;
    }

    private long parseLongSetting(
        Map<String, AppSetting> stored,
        Map<String, AppConfigResponse.SettingMeta> meta,
        String key,
        long defaultVal,
        long min,
        long max
    ) {
        String defaultStr = Long.toString(defaultVal);
        AppSetting setting = stored.get(key);
        if (setting != null && setting.getSettingValue() != null) {
            try {
                long parsed = Long.parseLong(setting.getSettingValue().trim());
                if (parsed >= min && parsed <= max) {
                    meta.put(key, new AppConfigResponse.SettingMeta(SOURCE_DATABASE, defaultStr, setting.getUpdatedAt()));
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                // Fall through
            }
            logger.warn("Invalid stored long '{}' for '{}', falling back to default {}", setting.getSettingValue(), key, defaultVal);
        }
        meta.put(key, new AppConfigResponse.SettingMeta(SOURCE_DEFAULT, defaultStr, null));
        return defaultVal;
    }

    private static double validateMinRating(Double value) {
        if (value == null || !Double.isFinite(value)) {
            throw new IllegalArgumentException("minRating must be a valid number between 0.0 and 10.0");
        }
        if (value < MIN_ALLOWED_RATING || value > MAX_ALLOWED_RATING) {
            throw new IllegalArgumentException("minRating must be between 0.0 and 10.0");
        }
        return roundToOneDecimal(value);
    }

    private static String validateLanguage(String raw) {
        if (raw == null || raw.isBlank()) {
            return ANY_LANGUAGE;
        }
        String trimmed = raw.trim();
        if ("*".equals(trimmed) || ANY_LANGUAGE.equalsIgnoreCase(trimmed)) {
            return ANY_LANGUAGE;
        }
        if (!LANGUAGE_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("requiredLanguage must be 'ALL' or a valid language code (1-16 alphanumeric chars)");
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    private static String normalizeLanguageDefault(String raw) {
        try {
            return validateLanguage(raw);
        } catch (IllegalArgumentException ignored) {
            return "en";
        }
    }

    private static String validateApiBaseUrl(String raw) {
        return validateApiBaseUrl(raw, false);
    }

    private static String validateApiBaseUrl(String raw, boolean allowPrivateHosts) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("apiBaseUrl must be a valid http(s) URL");
        }
        String trimmed = raw.trim();
        String normalized = trimmed.endsWith("/") ? trimmed : trimmed + "/";
        if (normalized.length() > 255) {
            throw new IllegalArgumentException("apiBaseUrl must not exceed 255 characters");
        }
        try {
            URI rawUri = URI.create(trimmed);
            if (rawUri.getRawUserInfo() != null || rawUri.getRawQuery() != null || rawUri.getRawFragment() != null) {
                throw new IllegalArgumentException("apiBaseUrl must not contain userinfo, query parameters, or fragments");
            }
            URI uri = URI.create(normalized);
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                throw new IllegalArgumentException("apiBaseUrl must use http or https scheme");
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                throw new IllegalArgumentException("apiBaseUrl must include a valid host");
            }
            if (!allowPrivateHosts && isDisallowedHost(host)) {
                throw new IllegalArgumentException("apiBaseUrl must target a public host");
            }
            return normalized;
        } catch (IllegalArgumentException ex) {
            if (ex.getMessage() != null && ex.getMessage().startsWith("apiBaseUrl")) {
                throw ex;
            }
            throw new IllegalArgumentException("apiBaseUrl is not a valid URL: " + raw);
        }
    }

    private static boolean isDisallowedHost(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        if ("localhost".equals(lower) || lower.endsWith(".localhost") || lower.endsWith(".local") || lower.endsWith(".internal")) {
            return true;
        }
        try {
            for (InetAddress addr : InetAddress.getAllByName(host)) {
                if (addr.isLoopbackAddress() || addr.isLinkLocalAddress() || addr.isSiteLocalAddress()
                    || addr.isAnyLocalAddress() || addr.isMulticastAddress()) {
                    return true;
                }
            }
        } catch (UnknownHostException ignored) {
            // Unresolvable hostnames fail safely at request time.
        }
        return false;
    }

    private static String normalizeBaseUrlDefault(String raw) {
        try {
            return validateApiBaseUrl(raw, true);
        } catch (IllegalArgumentException ignored) {
            return DEFAULT_API_BASE_URL;
        }
    }

    private static int validateRange(int value, int min, int max, String fieldName) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(fieldName + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static long validateRange(long value, long min, long max, String fieldName) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(fieldName + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static double roundToOneDecimal(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private record Defaults(
        boolean pollingEnabled,
        double minRating,
        String requiredLanguage,
        String apiBaseUrl,
        long pollingIntervalMs,
        int recentDaysWindow,
        boolean backfillEnabled,
        int backfillBatchSize,
        long backfillIntervalMs,
        boolean cleanupEnabled,
        int cleanupRetentionDays,
        long cleanupIntervalMs,
        int logsBufferSize,
        int logsMaxSseClients,
        long logsSseHeartbeatMs
    ) {
    }

    public record ConfigSnapshot(
        boolean pollingEnabled,
        double minRating,
        String requiredLanguage,
        String apiBaseUrl,
        long pollingIntervalMs,
        int recentDaysWindow,
        boolean backfillEnabled,
        int backfillBatchSize,
        long backfillIntervalMs,
        boolean cleanupEnabled,
        int cleanupRetentionDays,
        long cleanupIntervalMs,
        int logsBufferSize,
        int logsMaxSseClients,
        long logsSseHeartbeatMs,
        Map<String, AppSetting> storedOverrides,
        Map<String, AppConfigResponse.SettingMeta> metadata
    ) {
    }

    public record ConfigChangeEvent(ConfigSnapshot previous, ConfigSnapshot current) {
    }
}
