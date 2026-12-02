package ar.com.martinrevert.movienotifier.controller;

import ar.com.martinrevert.movienotifier.config.TimeConfig;
import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import ar.com.martinrevert.movienotifier.model.Subscription;
import ar.com.martinrevert.movienotifier.service.NotifiedMoviesService;
import ar.com.martinrevert.movienotifier.service.SubscriptionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
    NotifiedMoviesController.class,
    SubscriptionController.class,
    HealthController.class,
    GlobalExceptionHandler.class
})
@Import(TimeConfig.class)
class ApiControllersWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private NotifiedMoviesService notifiedMoviesService;

    @MockitoBean
    private SubscriptionService subscriptionService;

    @Test
    void healthReturnsUp() throws Exception {
        mockMvc.perform(get("/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void recentMoviesSerializesExpectedJsonFields() throws Exception {
        NotifiedMovie movie = new NotifiedMovie(
            58345,
            "Inception",
            LocalDateTime.of(2026, 9, 7, 22, 10, 5),
            true
        );
        when(notifiedMoviesService.getRecentlyNotifiedMovies()).thenReturn(List.of(movie));

        mockMvc.perform(get("/api/movies/recent"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].movieId").value(58345))
            .andExpect(jsonPath("$[0].title").value("Inception"))
            .andExpect(jsonPath("$[0].notifiedAt").value("2026-09-07T22:10:05"))
            .andExpect(jsonPath("$[0].notified").doesNotExist());
    }

    @Test
    void subscribeReturnsOkWithDto() throws Exception {
        Subscription sub = new Subscription("token-xyz", LocalDateTime.of(2026, 9, 8, 12, 0, 0));
        sub.setId(1L);
        when(subscriptionService.subscribe("token-xyz")).thenReturn(sub);

        mockMvc.perform(post("/api/subscriptions/subscribe").param("token", "token-xyz"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(1))
            .andExpect(jsonPath("$.registrationToken").value("token-xyz"))
            .andExpect(jsonPath("$.subscribedAt").value("2026-09-08T12:00:00"));
    }

    @Test
    void subscribeReturns400WhenTokenIsMissing() throws Exception {
        mockMvc.perform(post("/api/subscriptions/subscribe"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void subscribeReturns400WhenTokenIsBlank() throws Exception {
        when(subscriptionService.subscribe("   "))
            .thenThrow(new IllegalArgumentException("FCM registration token must not be null or blank"));

        mockMvc.perform(post("/api/subscriptions/subscribe").param("token", "   "))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.message").value("FCM registration token must not be null or blank"));
    }

    @Test
    void unsubscribeReturns204WhenValidAnd400WhenBlank() throws Exception {
        mockMvc.perform(post("/api/subscriptions/unsubscribe").param("token", "token-xyz"))
            .andExpect(status().isNoContent());

        doThrow(new IllegalArgumentException("FCM registration token must not be null or blank"))
            .when(subscriptionService).unsubscribe("");

        mockMvc.perform(post("/api/subscriptions/unsubscribe").param("token", ""))
            .andExpect(status().isBadRequest());
    }
}
