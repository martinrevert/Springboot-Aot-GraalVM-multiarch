package ar.com.martinrevert.movienotifier.controller;

import ar.com.martinrevert.movienotifier.config.TimeConfig;
import ar.com.martinrevert.movienotifier.dto.AppConfigResponse;
import ar.com.martinrevert.movienotifier.dto.DashboardSummaryResponse;
import ar.com.martinrevert.movienotifier.dto.LastMulticastResponse;
import ar.com.martinrevert.movienotifier.dto.MinRatingConfigResponse;
import ar.com.martinrevert.movienotifier.dto.MovieTableRowResponse;
import ar.com.martinrevert.movienotifier.dto.PagedMoviesResponse;
import ar.com.martinrevert.movienotifier.logging.LogBufferService;
import ar.com.martinrevert.movienotifier.logging.LogEntry;
import ar.com.martinrevert.movienotifier.service.DashboardService;
import ar.com.martinrevert.movienotifier.service.DynamicSchedulingCoordinator;
import ar.com.martinrevert.movienotifier.service.MovieCleanupService;
import ar.com.martinrevert.movienotifier.service.MovieMetadataBackfillService;
import ar.com.martinrevert.movienotifier.service.NotifiedMoviesService;
import ar.com.martinrevert.movienotifier.service.RuntimeConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
    DashboardController.class,
    LogsController.class,
    NotifiedMoviesController.class,
    GlobalExceptionHandler.class
})
@Import(TimeConfig.class)
class DashboardAndLogsWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DashboardService dashboardService;

    @MockitoBean
    private RuntimeConfigService runtimeConfigService;

    @MockitoBean
    private LogBufferService logBufferService;

    @MockitoBean
    private NotifiedMoviesService notifiedMoviesService;

    @MockitoBean
    private MovieMetadataBackfillService movieMetadataBackfillService;

    @MockitoBean
    private MovieCleanupService movieCleanupService;

    @MockitoBean
    private DynamicSchedulingCoordinator dynamicSchedulingCoordinator;

    @Test
    void getDashboardReturnsServiceMetricsAndLastMulticast() throws Exception {
        DashboardSummaryResponse summary = new DashboardSummaryResponse(
            "UP",
            "0.2.0",
            Instant.parse("2026-12-02T10:00:00Z"),
            3600L,
            12L,
            120L,
            40L,
            80L,
            new MinRatingConfigResponse(6.8, "DATABASE", LocalDateTime.of(2026, 12, 2, 10, 30)),
            new DashboardSummaryResponse.PollingStatus(
                "https://movies-api.accel.li/api/v2/",
                60000L,
                Instant.parse("2026-12-02T10:59:00Z"),
                "OK",
                20,
                2,
                1,
                312L,
                null
            ),
            new LastMulticastResponse(
                7L,
                991,
                "Interstellar",
                "https://img/interstellar.jpg",
                8.7,
                "Sci-Fi, Drama",
                "US",
                LocalDateTime.of(2026, 12, 2, 10, 59),
                12,
                12,
                0,
                0,
                1,
                185L,
                "SUCCESS",
                null
            )
        );
        when(dashboardService.getSummary()).thenReturn(summary);

        mockMvc.perform(get("/api/dashboard"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.subscriberCount").value(12))
            .andExpect(jsonPath("$.ratingConfig.minRating").value(6.8))
            .andExpect(jsonPath("$.lastMulticast.movieTitle").value("Interstellar"))
            .andExpect(jsonPath("$.lastMulticast.successCount").value(12));
    }

    @Test
    void putMinRatingUpdatesThreshold() throws Exception {
        when(runtimeConfigService.updateMinRating(7.2))
            .thenReturn(new MinRatingConfigResponse(7.2, "DATABASE", LocalDateTime.of(2026, 12, 2, 12, 0)));

        mockMvc.perform(put("/api/config/min-rating")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"minRating\": 7.2}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.minRating").value(7.2))
            .andExpect(jsonPath("$.source").value("DATABASE"));
    }

    @Test
    void putMinRatingReturns400OnMissingOrInvalidValue() throws Exception {
        mockMvc.perform(put("/api/config/min-rating")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));

        when(runtimeConfigService.updateMinRating(11.0))
            .thenThrow(new IllegalArgumentException("minRating must be between 0.0 and 10.0"));

        mockMvc.perform(put("/api/config/min-rating")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"minRating\": 11.0}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("minRating must be between 0.0 and 10.0"));
    }

    @Test
    void logsEndpointsReturnRecentEntriesAndSseHeaders() throws Exception {
        when(logBufferService.getRecent(100)).thenReturn(List.of(
            new LogEntry(1L, Instant.parse("2026-12-02T12:00:00Z"), "INFO", "MoviePollingService", "vt-1", "Polling...")
        ));
        when(logBufferService.resolveLastEventSeq("deadbeef:42")).thenReturn(null);
        when(logBufferService.subscribe(any())).thenReturn(new SseEmitter(0L));

        mockMvc.perform(get("/api/logs/recent").param("limit", "100"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].seq").value(1))
            .andExpect(jsonPath("$[0].level").value("INFO"));

        mockMvc.perform(get("/api/logs/stream").header("Last-Event-ID", "deadbeef:42"))
            .andExpect(status().isOk())
            .andExpect(header().string("X-Accel-Buffering", "no"));
        verify(logBufferService).resolveLastEventSeq("deadbeef:42");
    }

    @Test
    void listMoviesReturnsPagedTablePayload() throws Exception {
        PagedMoviesResponse page = new PagedMoviesResponse(
            List.of(new MovieTableRowResponse(
                10,
                "Arrival",
                LocalDateTime.of(2026, 12, 2, 9, 0),
                true,
                7.9,
                "en",
                "Sci-Fi, Drama",
                2016,
                "https://img/arrival.jpg"
            )),
            0,
            25,
            1,
            1,
            1,
            0
        );
        when(notifiedMoviesService.getMoviesPage(0, 25, "NOTIFIED", "arrival", "rating", "desc"))
            .thenReturn(page);

        mockMvc.perform(get("/api/movies")
                .param("page", "0")
                .param("size", "25")
                .param("status", "NOTIFIED")
                .param("q", "arrival")
                .param("sortBy", "rating")
                .param("sortDir", "desc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].title").value("Arrival"))
            .andExpect(jsonPath("$.items[0].rating").value(7.9))
            .andExpect(jsonPath("$.totalNotified").value(1));
    }

    @Test
    void fullConfigEndpointsReadUpdateResetRerunBackfillAndRunCleanup() throws Exception {
        AppConfigResponse sample = new AppConfigResponse(
            new AppConfigResponse.PollingConfig(true, 6.8, "en", "https://movies-api.accel.li/api/v2/", 60000L, 15),
            new AppConfigResponse.BackfillConfig(true, 15, 30000L, false),
            new AppConfigResponse.CleanupConfig(true, 30, 86_400_000L, null, 0),
            new AppConfigResponse.LogsConfig(400, 10, 20000L),
            new AppConfigResponse.BootstrapConfig("0.3.0", 10000, 10000L, 15000L, "http://localhost:5000", 4, 3, 1, 5000L, 60000L),
            Map.of("min_rating", new AppConfigResponse.SettingMeta("DATABASE", "6.5", LocalDateTime.of(2026, 12, 2, 12, 0)))
        );
        when(movieMetadataBackfillService.isCompleted()).thenReturn(false);
        when(movieCleanupService.getLastCleanup())
            .thenReturn(new MovieCleanupService.CleanupSnapshot(Instant.parse("2026-12-02T12:00:00Z"), 4));
        when(runtimeConfigService.getAppConfig(false)).thenReturn(sample);
        when(runtimeConfigService.updateAppConfig(any(), anyBoolean())).thenReturn(sample);
        when(runtimeConfigService.resetToDefaults(anyBoolean())).thenReturn(sample);

        mockMvc.perform(get("/api/config"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.polling.minRating").value(6.8))
            .andExpect(jsonPath("$.cleanup.retentionDays").value(30))
            .andExpect(jsonPath("$.cleanup.lastDeletedCount").value(4))
            .andExpect(jsonPath("$.bootstrap.appVersion").value("0.3.0"))
            .andExpect(jsonPath("$.bootstrap.cleanupInitialDelayMs").value(60000));

        mockMvc.perform(put("/api/config")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"minRating\": 6.8, \"pollingEnabled\": true, \"cleanupRetentionDays\": 30}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.polling.minRating").value(6.8));

        mockMvc.perform(put("/api/config")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/config/reset"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.polling.enabled").value(true));

        mockMvc.perform(post("/api/config/backfill/rerun"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.backfill.completed").value(false));
        verify(dynamicSchedulingCoordinator).triggerBackfillNow();

        mockMvc.perform(post("/api/config/cleanup/run"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.cleanup.lastDeletedCount").value(4));
        verify(dynamicSchedulingCoordinator).runCleanupNow();
    }
}
