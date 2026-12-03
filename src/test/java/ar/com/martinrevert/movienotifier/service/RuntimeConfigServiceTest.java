package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.dto.AppConfigResponse;
import ar.com.martinrevert.movienotifier.dto.MinRatingConfigResponse;
import ar.com.martinrevert.movienotifier.dto.UpdateAppConfigRequest;
import ar.com.martinrevert.movienotifier.model.AppSetting;
import ar.com.martinrevert.movienotifier.repository.AppSettingRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RuntimeConfigServiceTest {

    @Mock
    private AppSettingRepository appSettingRepository;

    private final Clock fixedClock = Clock.fixed(Instant.parse("2026-12-02T15:00:00Z"), ZoneOffset.UTC);

    @Test
    void fallsBackToDefaultWhenSettingNotInDatabase() {
        when(appSettingRepository.findAll()).thenReturn(List.of());
        RuntimeConfigService service = new RuntimeConfigService(appSettingRepository, 6.5, fixedClock);

        MinRatingConfigResponse config = service.getMinRatingConfig();

        assertEquals(6.5, config.minRating());
        assertEquals(RuntimeConfigService.SOURCE_DEFAULT, config.source());
        assertNull(config.updatedAt());
    }

    @Test
    void loadsPersistedRatingFromDatabase() {
        LocalDateTime updatedAt = LocalDateTime.of(2026, 12, 1, 10, 30);
        when(appSettingRepository.findAll())
            .thenReturn(List.of(new AppSetting(RuntimeConfigService.MIN_RATING_KEY, "7.4", updatedAt)));
        RuntimeConfigService service = new RuntimeConfigService(appSettingRepository, 6.5, fixedClock);

        MinRatingConfigResponse config = service.getMinRatingConfig();

        assertEquals(7.4, config.minRating());
        assertEquals(RuntimeConfigService.SOURCE_DATABASE, config.source());
        assertEquals(updatedAt, config.updatedAt());
    }

    @Test
    void doesNotCacheTransientDatabaseReadFailureAndRecoversOnNextRead() {
        LocalDateTime updatedAt = LocalDateTime.of(2026, 12, 1, 10, 30);
        when(appSettingRepository.findAll())
            .thenThrow(new RuntimeException("DB temporarily down"))
            .thenReturn(List.of(new AppSetting(RuntimeConfigService.MIN_RATING_KEY, "7.8", updatedAt)));
        RuntimeConfigService service = new RuntimeConfigService(appSettingRepository, 6.5, fixedClock);

        MinRatingConfigResponse first = service.getMinRatingConfig();
        assertEquals(6.5, first.minRating());
        assertEquals(RuntimeConfigService.SOURCE_DEFAULT, first.source());

        MinRatingConfigResponse second = service.getMinRatingConfig();
        assertEquals(7.8, second.minRating());
        assertEquals(RuntimeConfigService.SOURCE_DATABASE, second.source());
        assertEquals(updatedAt, second.updatedAt());
    }

    @Test
    void updateMinRatingPersistsRoundedValueAndUpdatesCache() {
        when(appSettingRepository.findAll()).thenReturn(List.of());
        RuntimeConfigService service = new RuntimeConfigService(appSettingRepository, 6.5, fixedClock);

        MinRatingConfigResponse updated = service.updateMinRating(7.26);

        assertEquals(7.3, updated.minRating());
        assertEquals(7.3, service.getMinRating());
        assertEquals(RuntimeConfigService.SOURCE_DATABASE, updated.source());
        assertEquals(LocalDateTime.of(2026, 12, 2, 15, 0), updated.updatedAt());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AppSetting>> captor = ArgumentCaptor.forClass(List.class);
        verify(appSettingRepository).saveAllAndFlush(captor.capture());
        assertEquals(1, captor.getValue().size());
        assertEquals(RuntimeConfigService.MIN_RATING_KEY, captor.getValue().getFirst().getSettingKey());
        assertEquals("7.3", captor.getValue().getFirst().getSettingValue());
    }

    @Test
    void updateMinRatingRejectsInvalidValues() {
        RuntimeConfigService service = new RuntimeConfigService(appSettingRepository, 6.5, fixedClock);

        assertThrows(IllegalArgumentException.class, () -> service.updateMinRating(null));
        assertThrows(IllegalArgumentException.class, () -> service.updateMinRating(-0.1));
        assertThrows(IllegalArgumentException.class, () -> service.updateMinRating(10.1));
        assertThrows(IllegalArgumentException.class, () -> service.updateMinRating(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> service.updateMinRating(Double.POSITIVE_INFINITY));
    }

    @Test
    void updateAppConfigPersistsMultipleSettingsAndNotifiesListeners() {
        when(appSettingRepository.findAll()).thenReturn(List.of());
        RuntimeConfigService service = new RuntimeConfigService(appSettingRepository, 6.5, fixedClock);

        AtomicReference<RuntimeConfigService.ConfigChangeEvent> received = new AtomicReference<>();
        service.addChangeListener(received::set);

        AppConfigResponse updated = service.updateAppConfig(
            new UpdateAppConfigRequest(
                false,
                7.14,
                "ALL",
                "https://yts.example/api/v2",
                120_000L,
                30,
                false,
                25,
                45_000L,
                false,
                45,
                43_200_000L,
                800,
                15,
                10_000L
            ),
            true
        );

        assertFalse(updated.polling().enabled());
        assertEquals(7.1, updated.polling().minRating());
        assertEquals("ALL", updated.polling().requiredLanguage());
        assertEquals("https://yts.example/api/v2/", updated.polling().apiBaseUrl());
        assertEquals(120_000L, updated.polling().intervalMs());
        assertEquals(30, updated.polling().recentDaysWindow());
        assertFalse(updated.backfill().enabled());
        assertEquals(25, updated.backfill().batchSize());
        assertEquals(45_000L, updated.backfill().intervalMs());
        assertTrue(updated.backfill().completed());
        assertFalse(updated.cleanup().enabled());
        assertEquals(45, updated.cleanup().retentionDays());
        assertEquals(43_200_000L, updated.cleanup().intervalMs());
        assertEquals(800, updated.logs().bufferSize());
        assertEquals(15, updated.logs().maxSseClients());
        assertEquals(10_000L, updated.logs().sseHeartbeatMs());
        assertEquals(RuntimeConfigService.SOURCE_DATABASE, updated.metadata().get(RuntimeConfigService.API_BASE_URL_KEY).source());
        assertEquals(RuntimeConfigService.SOURCE_DATABASE, updated.metadata().get(RuntimeConfigService.CLEANUP_RETENTION_DAYS_KEY).source());

        assertNotNull(received.get());
        assertTrue(received.get().previous().pollingEnabled());
        assertFalse(received.get().current().pollingEnabled());
        assertFalse(received.get().current().cleanupEnabled());
        assertEquals(45, received.get().current().cleanupRetentionDays());
        assertEquals(800, received.get().current().logsBufferSize());
    }

    @Test
    void updateAppConfigRejectsInvalidUrlLanguageAndOutOfRangeNumbers() {
        RuntimeConfigService service = new RuntimeConfigService(appSettingRepository, 6.5, fixedClock);

        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, "file:///etc/passwd", null, null, null, null, null, null, null, null, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, "https://yts.example/api/v2?token=1", null, null, null, null, null, null, null, null, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, "https://user:pass@yts.example/api/v2", null, null, null, null, null, null, null, null, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, "http://127.0.0.1:8080/api/v2", null, null, null, null, null, null, null, null, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, "http://169.254.169.254/latest/meta-data", null, null, null, null, null, null, null, null, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, "http://localhost:10000/api/v2", null, null, null, null, null, null, null, null, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, "en;drop table", null, null, null, null, null, null, null, null, null, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, null, 1_000L, null, null, null, null, null, null, null, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, null, null, null, null, 999, null, null, null, null, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, null, null, null, null, null, null, null, 3, null, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, null, null, null, null, null, null, null, null, 60_000L, null, null, null),
            false
        ));
        assertThrows(IllegalArgumentException.class, () -> service.updateAppConfig(
            new UpdateAppConfigRequest(null, null, null, null, null, null, null, null, null, null, null, null, 10, null, null),
            false
        ));
    }

    @Test
    void resetToDefaultsClearsOverridesAndRestoresDefaults() {
        LocalDateTime updatedAt = LocalDateTime.of(2026, 12, 1, 10, 30);
        when(appSettingRepository.findAll()).thenReturn(List.of(
            new AppSetting(RuntimeConfigService.MIN_RATING_KEY, "8.2", updatedAt),
            new AppSetting(RuntimeConfigService.POLLING_ENABLED_KEY, "false", updatedAt)
        ));
        RuntimeConfigService service = new RuntimeConfigService(appSettingRepository, 6.5, fixedClock);

        assertEquals(8.2, service.getMinRating());
        assertFalse(service.isPollingEnabled());

        AppConfigResponse reset = service.resetToDefaults(false);

        verify(appSettingRepository).deleteAllInBatch();
        verify(appSettingRepository).flush();
        assertEquals(6.5, reset.polling().minRating());
        assertTrue(reset.polling().enabled());
        assertEquals(RuntimeConfigService.SOURCE_DEFAULT, reset.metadata().get(RuntimeConfigService.MIN_RATING_KEY).source());
    }

    @Test
    void matchesLanguageSupportsAllAndCaseInsensitiveCodes() {
        assertTrue(RuntimeConfigService.matchesLanguage("es", "ALL"));
        assertTrue(RuntimeConfigService.matchesLanguage(null, "ALL"));
        assertTrue(RuntimeConfigService.matchesLanguage("EN", "en"));
        assertFalse(RuntimeConfigService.matchesLanguage("es", "en"));
        assertFalse(RuntimeConfigService.matchesLanguage(null, "en"));
    }
}
