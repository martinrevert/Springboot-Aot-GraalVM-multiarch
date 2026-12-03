package ar.com.martinrevert.movienotifier.controller;

import ar.com.martinrevert.movienotifier.dto.AppConfigResponse;
import ar.com.martinrevert.movienotifier.dto.DashboardSummaryResponse;
import ar.com.martinrevert.movienotifier.dto.MinRatingConfigResponse;
import ar.com.martinrevert.movienotifier.dto.UpdateAppConfigRequest;
import ar.com.martinrevert.movienotifier.dto.UpdateMinRatingRequest;
import ar.com.martinrevert.movienotifier.service.DashboardService;
import ar.com.martinrevert.movienotifier.service.DynamicSchedulingCoordinator;
import ar.com.martinrevert.movienotifier.service.MovieCleanupService;
import ar.com.martinrevert.movienotifier.service.MovieMetadataBackfillService;
import ar.com.martinrevert.movienotifier.service.RuntimeConfigService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class DashboardController {

    private final DashboardService dashboardService;
    private final RuntimeConfigService runtimeConfigService;
    private final ObjectProvider<MovieMetadataBackfillService> backfillServiceProvider;
    private final ObjectProvider<MovieCleanupService> cleanupServiceProvider;
    private final ObjectProvider<DynamicSchedulingCoordinator> schedulingCoordinatorProvider;

    public DashboardController(
        DashboardService dashboardService,
        RuntimeConfigService runtimeConfigService,
        ObjectProvider<MovieMetadataBackfillService> backfillServiceProvider,
        ObjectProvider<MovieCleanupService> cleanupServiceProvider,
        ObjectProvider<DynamicSchedulingCoordinator> schedulingCoordinatorProvider
    ) {
        this.dashboardService = dashboardService;
        this.runtimeConfigService = runtimeConfigService;
        this.backfillServiceProvider = backfillServiceProvider;
        this.cleanupServiceProvider = cleanupServiceProvider;
        this.schedulingCoordinatorProvider = schedulingCoordinatorProvider;
    }

    /**
     * Returns operational metrics, polling status, active rating threshold, and last multicast summary.
     */
    @GetMapping("/dashboard")
    public ResponseEntity<DashboardSummaryResponse> getDashboard() {
        return ResponseEntity.ok(dashboardService.getSummary());
    }

    /**
     * Returns all live-editable runtime settings along with read-only startup parameters and source metadata.
     */
    @GetMapping("/config")
    public ResponseEntity<AppConfigResponse> getConfig() {
        return ResponseEntity.ok(withLiveRuntimeStatus(runtimeConfigService.getAppConfig(isBackfillCompleted())));
    }

    /**
     * Atomically validates, persists, and applies one or more runtime configuration settings.
     */
    @PutMapping("/config")
    public ResponseEntity<AppConfigResponse> updateConfig(@RequestBody(required = false) UpdateAppConfigRequest request) {
        if (request == null || request.isEmpty()) {
            throw new IllegalArgumentException("Request body must provide at least one configuration setting to update");
        }
        AppConfigResponse updated = runtimeConfigService.updateAppConfig(request, false);
        return ResponseEntity.ok(withLiveRuntimeStatus(updated));
    }

    /**
     * Clears all persisted runtime overrides in {@code app_settings} and restores application defaults.
     */
    @PostMapping("/config/reset")
    public ResponseEntity<AppConfigResponse> resetConfig() {
        AppConfigResponse reset = runtimeConfigService.resetToDefaults(false);
        return ResponseEntity.ok(withLiveRuntimeStatus(reset));
    }

    /**
     * Resets in-memory backfill completion/retry state and triggers an immediate backfill scan.
     */
    @PostMapping("/config/backfill/rerun")
    public ResponseEntity<AppConfigResponse> rerunBackfill() {
        DynamicSchedulingCoordinator coordinator = schedulingCoordinatorProvider.getIfAvailable();
        if (coordinator != null) {
            coordinator.triggerBackfillNow();
        } else {
            MovieMetadataBackfillService backfillService = backfillServiceProvider.getIfAvailable();
            if (backfillService != null) {
                backfillService.resetCompleted();
            }
        }
        return ResponseEntity.ok(withLiveRuntimeStatus(runtimeConfigService.getAppConfig(isBackfillCompleted())));
    }

    /**
     * Runs expired-movie retention cleanup immediately on demand.
     */
    @PostMapping("/config/cleanup/run")
    public ResponseEntity<AppConfigResponse> runCleanupNow() {
        DynamicSchedulingCoordinator coordinator = schedulingCoordinatorProvider.getIfAvailable();
        if (coordinator != null) {
            coordinator.runCleanupNow();
        } else {
            MovieCleanupService cleanupService = cleanupServiceProvider.getIfAvailable();
            if (cleanupService != null) {
                cleanupService.cleanupExpiredMovies(true);
            }
        }
        return ResponseEntity.ok(withLiveRuntimeStatus(runtimeConfigService.getAppConfig(isBackfillCompleted())));
    }

    /**
     * Returns the current minimum IMDb rating threshold configuration.
     */
    @GetMapping("/config/min-rating")
    public ResponseEntity<MinRatingConfigResponse> getMinRating() {
        return ResponseEntity.ok(runtimeConfigService.getMinRatingConfig());
    }

    /**
     * Updates and persists the minimum IMDb rating threshold used for new movie notifications.
     */
    @PutMapping("/config/min-rating")
    public ResponseEntity<MinRatingConfigResponse> updateMinRating(@RequestBody(required = false) UpdateMinRatingRequest request) {
        if (request == null || request.minRating() == null) {
            throw new IllegalArgumentException("Request body must provide a valid 'minRating' value between 0.0 and 10.0");
        }
        return ResponseEntity.ok(runtimeConfigService.updateMinRating(request.minRating()));
    }

    private boolean isBackfillCompleted() {
        MovieMetadataBackfillService backfillService = backfillServiceProvider.getIfAvailable();
        return backfillService != null && backfillService.isCompleted();
    }

    private AppConfigResponse withLiveRuntimeStatus(AppConfigResponse response) {
        if (response == null) {
            return null;
        }
        AppConfigResponse.BackfillConfig bf = response.backfill();
        MovieMetadataBackfillService backfillService = backfillServiceProvider.getIfAvailable();
        if (backfillService != null && bf != null) {
            bf = new AppConfigResponse.BackfillConfig(
                bf.enabled(),
                bf.batchSize(),
                bf.intervalMs(),
                backfillService.isCompleted()
            );
        }

        AppConfigResponse.CleanupConfig cl = response.cleanup();
        MovieCleanupService cleanupService = cleanupServiceProvider.getIfAvailable();
        if (cleanupService != null && cl != null) {
            MovieCleanupService.CleanupSnapshot snap = cleanupService.getLastCleanup();
            if (snap != null) {
                cl = new AppConfigResponse.CleanupConfig(
                    cl.enabled(),
                    cl.retentionDays(),
                    cl.intervalMs(),
                    snap.lastRunAt(),
                    snap.lastDeletedCount()
                );
            }
        }

        return new AppConfigResponse(
            response.polling(),
            bf,
            cl,
            response.logs(),
            response.bootstrap(),
            response.metadata()
        );
    }
}
