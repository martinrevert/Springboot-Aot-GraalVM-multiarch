package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.dto.DashboardSummaryResponse;
import ar.com.martinrevert.movienotifier.dto.MinRatingConfigResponse;
import ar.com.martinrevert.movienotifier.model.MulticastDelivery;
import ar.com.martinrevert.movienotifier.repository.MulticastDeliveryRepository;
import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import ar.com.martinrevert.movienotifier.repository.SubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private NotifiedMovieRepository notifiedMovieRepository;

    @Mock
    private MulticastDeliveryRepository multicastDeliveryRepository;

    @Mock
    private RuntimeConfigService runtimeConfigService;

    @Test
    void aggregatesCountsPollingTelemetryAndLastMulticast() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-02T10:00:00Z"));
        Clock clock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };

        PollingStatusTracker tracker = new PollingStatusTracker(clock);
        assertEquals(PollingStatusTracker.STATUS_IDLE, tracker.getSnapshot().lastStatus());

        now.set(Instant.parse("2026-12-02T10:05:00Z"));
        tracker.recordSuccess(20, 3, 1, 245L);

        MulticastDelivery delivery = new MulticastDelivery();
        delivery.setId(9L);
        delivery.setMovieId(500);
        delivery.setMovieTitle("Arrival");
        delivery.setSentAt(LocalDateTime.of(2026, 12, 2, 10, 5));
        delivery.setTotalTargets(4);
        delivery.setSuccessCount(4);
        delivery.setStatus(MulticastDelivery.STATUS_SUCCESS);

        when(subscriptionRepository.count()).thenReturn(4L);
        when(notifiedMovieRepository.countNotified()).thenReturn(30L);
        when(notifiedMovieRepository.countSkipped()).thenReturn(70L);
        when(multicastDeliveryRepository.findTopByOrderBySentAtDescIdDesc()).thenReturn(Optional.of(delivery));
        when(runtimeConfigService.isPollingEnabled()).thenReturn(true);
        when(runtimeConfigService.getApiBaseUrl()).thenReturn("https://movies-api.accel.li/api/v2/");
        when(runtimeConfigService.getPollingIntervalMs()).thenReturn(60000L);
        when(runtimeConfigService.getMinRatingConfig())
            .thenReturn(new MinRatingConfigResponse(7.0, "DATABASE", LocalDateTime.of(2026, 12, 2, 9, 0)));

        DashboardService service = new DashboardService(
            subscriptionRepository,
            notifiedMovieRepository,
            multicastDeliveryRepository,
            runtimeConfigService,
            tracker,
            "1.2.3"
        );

        DashboardSummaryResponse summary = service.getSummary();
        assertEquals("UP", summary.status());
        assertEquals("1.2.3", summary.version());
        assertEquals(300L, summary.uptimeSeconds());
        assertEquals(4L, summary.subscriberCount());
        assertEquals(100L, summary.totalMoviesCount());
        assertEquals(30L, summary.notifiedMoviesCount());
        assertEquals(70L, summary.skippedMoviesCount());
        assertEquals(7.0, summary.ratingConfig().minRating());
        assertEquals(PollingStatusTracker.STATUS_OK, summary.polling().lastStatus());
        assertEquals(20, summary.polling().lastCheckedCount());
        assertEquals(3, summary.polling().lastUnseenCount());
        assertEquals(1, summary.polling().lastNotifiedCount());
        assertNotNull(summary.lastMulticast());
        assertEquals("Arrival", summary.lastMulticast().movieTitle());
    }

    @Test
    void pollingStatusTrackerTruncatesLongFailureMessages() {
        Clock fixed = Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC);
        PollingStatusTracker tracker = new PollingStatusTracker(fixed);

        String longError = "x".repeat(400);
        tracker.recordFailure(50L, longError);

        PollingStatusTracker.PollingSnapshot snap = tracker.getSnapshot();
        assertEquals(PollingStatusTracker.STATUS_ERROR, snap.lastStatus());
        assertEquals(300, snap.lastError().length());
        assertEquals(50L, snap.lastDurationMs());

        tracker.recordSuccess(10, 0, 0, 12L);
        assertNull(tracker.getSnapshot().lastError());
        assertEquals(PollingStatusTracker.STATUS_OK, tracker.getSnapshot().lastStatus());
    }
}
