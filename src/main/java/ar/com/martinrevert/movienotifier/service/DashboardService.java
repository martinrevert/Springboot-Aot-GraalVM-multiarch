package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.dto.DashboardSummaryResponse;
import ar.com.martinrevert.movienotifier.dto.LastMulticastResponse;
import ar.com.martinrevert.movienotifier.repository.MulticastDeliveryRepository;
import ar.com.martinrevert.movienotifier.repository.NotifiedMovieRepository;
import ar.com.martinrevert.movienotifier.repository.SubscriptionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardService {

    private final SubscriptionRepository subscriptionRepository;
    private final NotifiedMovieRepository notifiedMovieRepository;
    private final MulticastDeliveryRepository multicastDeliveryRepository;
    private final RuntimeConfigService runtimeConfigService;
    private final PollingStatusTracker pollingStatusTracker;
    private final String appVersion;

    @Autowired
    public DashboardService(
        SubscriptionRepository subscriptionRepository,
        NotifiedMovieRepository notifiedMovieRepository,
        MulticastDeliveryRepository multicastDeliveryRepository,
        RuntimeConfigService runtimeConfigService,
        PollingStatusTracker pollingStatusTracker,
        @Value("${app.version:dev}") String appVersion
    ) {
        this.subscriptionRepository = subscriptionRepository;
        this.notifiedMovieRepository = notifiedMovieRepository;
        this.multicastDeliveryRepository = multicastDeliveryRepository;
        this.runtimeConfigService = runtimeConfigService;
        this.pollingStatusTracker = pollingStatusTracker;
        this.appVersion = appVersion;
    }

    @Transactional(readOnly = true)
    public DashboardSummaryResponse getSummary() {
        long subscribers = subscriptionRepository.count();
        long notified = notifiedMovieRepository.countNotified();
        long skipped = notifiedMovieRepository.countSkipped();
        long total = notified + skipped;

        LastMulticastResponse lastMulticast = multicastDeliveryRepository
            .findTopByOrderBySentAtDescIdDesc()
            .map(LastMulticastResponse::from)
            .orElse(null);

        PollingStatusTracker.PollingSnapshot snap = pollingStatusTracker.getSnapshot();
        DashboardSummaryResponse.PollingStatus pollingStatus = new DashboardSummaryResponse.PollingStatus(
            runtimeConfigService.isPollingEnabled(),
            runtimeConfigService.getApiBaseUrl(),
            runtimeConfigService.getPollingIntervalMs(),
            snap.lastPollAt(),
            snap.lastStatus(),
            snap.lastCheckedCount(),
            snap.lastUnseenCount(),
            snap.lastNotifiedCount(),
            snap.lastDurationMs(),
            snap.lastError()
        );

        return new DashboardSummaryResponse(
            "UP",
            appVersion,
            pollingStatusTracker.getStartedAt(),
            pollingStatusTracker.getUptimeSeconds(),
            subscribers,
            total,
            notified,
            skipped,
            runtimeConfigService.getMinRatingConfig(),
            pollingStatus,
            lastMulticast
        );
    }
}
