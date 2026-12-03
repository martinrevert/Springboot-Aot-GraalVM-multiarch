package ar.com.martinrevert.movienotifier.controller;

import ar.com.martinrevert.movienotifier.config.AdminApiAuthFilter;
import ar.com.martinrevert.movienotifier.config.TimeConfig;
import ar.com.martinrevert.movienotifier.dto.AppConfigResponse;
import ar.com.martinrevert.movienotifier.dto.DashboardSummaryResponse;
import ar.com.martinrevert.movienotifier.dto.MinRatingConfigResponse;
import ar.com.martinrevert.movienotifier.dto.PagedMoviesResponse;
import ar.com.martinrevert.movienotifier.logging.LogBufferService;
import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import ar.com.martinrevert.movienotifier.model.Subscription;
import ar.com.martinrevert.movienotifier.service.DashboardService;
import ar.com.martinrevert.movienotifier.service.DynamicSchedulingCoordinator;
import ar.com.martinrevert.movienotifier.service.MovieCleanupService;
import ar.com.martinrevert.movienotifier.service.MovieMetadataBackfillService;
import ar.com.martinrevert.movienotifier.service.NotifiedMoviesService;
import ar.com.martinrevert.movienotifier.service.RuntimeConfigService;
import ar.com.martinrevert.movienotifier.service.SubscriptionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
    DashboardController.class,
    LogsController.class,
    NotifiedMoviesController.class,
    SubscriptionController.class,
    HealthController.class,
    GlobalExceptionHandler.class
})
@Import({TimeConfig.class, AdminApiAuthFilter.class})
@TestPropertySource(properties = "app.admin.token=super-secret-token")
class AdminApiAuthWebMvcTest {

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
    private SubscriptionService subscriptionService;

    @MockitoBean
    private MovieMetadataBackfillService movieMetadataBackfillService;

    @MockitoBean
    private MovieCleanupService movieCleanupService;

    @MockitoBean
    private DynamicSchedulingCoordinator dynamicSchedulingCoordinator;

    @Test
    void rejectsAdminEndpointsWithoutOrWithInvalidToken() throws Exception {
        mockMvc.perform(get("/api/dashboard"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/config").header(AdminApiAuthFilter.ADMIN_TOKEN_HEADER, "wrong-token"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/config/cleanup/run"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/logs/recent"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/logs/stream"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/movies"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void allowsAdminEndpointsWithValidHeaderOrBearerToken() throws Exception {
        when(dashboardService.getSummary()).thenReturn(new DashboardSummaryResponse(
            "UP", "0.3.0", Instant.parse("2026-12-02T10:00:00Z"), 10L, 1L, 2L, 1L, 1L,
            new MinRatingConfigResponse(6.5, "DEFAULT", null),
            new DashboardSummaryResponse.PollingStatus("https://movies-api.accel.li/api/v2/", 60000L, null, "IDLE", 0, 0, 0, 0L, null),
            null
        ));
        when(runtimeConfigService.getAppConfig(false)).thenReturn(new AppConfigResponse(
            new AppConfigResponse.PollingConfig(true, 6.5, "en", "https://movies-api.accel.li/api/v2/", 60000L, 15),
            new AppConfigResponse.BackfillConfig(true, 15, 30000L, false),
            new AppConfigResponse.CleanupConfig(true, 30, 86_400_000L, null, 0),
            new AppConfigResponse.LogsConfig(400, 10, 20000L),
            new AppConfigResponse.BootstrapConfig("0.3.0", 10000, 10000L, 15000L, "http://localhost:5000", 4, 3, 1, 5000L, 60000L),
            Map.of()
        ));
        when(notifiedMoviesService.getMoviesPage(0, 25, "ALL", "", "notifiedAt", "desc"))
            .thenReturn(new PagedMoviesResponse(List.of(), 0, 25, 0, 0, 0, 0));
        when(logBufferService.subscribe(any())).thenReturn(new SseEmitter(0L));

        mockMvc.perform(get("/api/dashboard").header(AdminApiAuthFilter.ADMIN_TOKEN_HEADER, "super-secret-token"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/api/config").header(HttpHeaders.AUTHORIZATION, "Bearer super-secret-token"))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/movies").header(AdminApiAuthFilter.ADMIN_TOKEN_HEADER, "super-secret-token"))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/logs/stream").header(AdminApiAuthFilter.ADMIN_TOKEN_HEADER, "super-secret-token"))
            .andExpect(status().isOk());
    }

    @Test
    void keepsMobileAndHealthEndpointsPublicWithoutToken() throws Exception {
        when(notifiedMoviesService.getRecentlyNotifiedMovies()).thenReturn(List.of(
            new NotifiedMovie(1, "Public Movie", LocalDateTime.of(2026, 12, 2, 10, 0), true)
        ));
        Subscription sub = new Subscription("tok-1", LocalDateTime.of(2026, 12, 2, 10, 0));
        sub.setId(5L);
        when(subscriptionService.subscribe("tok-1")).thenReturn(sub);

        mockMvc.perform(get("/health"))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/movies/recent"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].title").value("Public Movie"));

        mockMvc.perform(post("/api/subscriptions/subscribe").param("token", "tok-1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(5));
    }
}
