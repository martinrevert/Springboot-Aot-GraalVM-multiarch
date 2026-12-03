package ar.com.martinrevert.movienotifier.config;

import ar.com.martinrevert.movienotifier.dto.AppConfigResponse;
import ar.com.martinrevert.movienotifier.dto.DashboardSummaryResponse;
import ar.com.martinrevert.movienotifier.dto.ErrorResponse;
import ar.com.martinrevert.movienotifier.dto.HealthResponse;
import ar.com.martinrevert.movienotifier.dto.LastMulticastResponse;
import ar.com.martinrevert.movienotifier.dto.MinRatingConfigResponse;
import ar.com.martinrevert.movienotifier.dto.MovieTableRowResponse;
import ar.com.martinrevert.movienotifier.dto.NotifiedMovieResponse;
import ar.com.martinrevert.movienotifier.dto.PagedMoviesResponse;
import ar.com.martinrevert.movienotifier.dto.SubscriptionResponse;
import ar.com.martinrevert.movienotifier.dto.UpdateAppConfigRequest;
import ar.com.martinrevert.movienotifier.dto.UpdateMinRatingRequest;
import ar.com.martinrevert.movienotifier.logging.LogEntry;
import ar.com.martinrevert.movienotifier.model.MovieDetailsResponse;
import ar.com.martinrevert.movienotifier.model.MovieResponse;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.AndroidNotification;
import com.google.firebase.messaging.ApnsConfig;
import com.google.firebase.messaging.Aps;
import com.google.firebase.messaging.ApsAlert;
import com.google.firebase.messaging.FcmOptions;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.Notification;
import com.google.firebase.messaging.WebpushConfig;
import com.google.firebase.messaging.internal.MessagingServiceErrorResponse;
import com.google.firebase.messaging.internal.MessagingServiceResponse;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.context.annotation.Configuration;

/**
 * Centralizes Spring AOT reflection hints on a Spring-managed {@link Configuration} bean
 * so GraalVM native-image compilation registers JSON/HTTP binding metadata for REST DTOs,
 * YTS API response models, and Firebase Admin SDK wire types.
 */
@Configuration(proxyBeanMethods = false)
@RegisterReflectionForBinding({
    AppConfigResponse.class,
    AppConfigResponse.PollingConfig.class,
    AppConfigResponse.BackfillConfig.class,
    AppConfigResponse.CleanupConfig.class,
    AppConfigResponse.LogsConfig.class,
    AppConfigResponse.BootstrapConfig.class,
    AppConfigResponse.SettingMeta.class,
    UpdateAppConfigRequest.class,
    ErrorResponse.class,
    HealthResponse.class,
    NotifiedMovieResponse.class,
    SubscriptionResponse.class,
    DashboardSummaryResponse.class,
    DashboardSummaryResponse.PollingStatus.class,
    LastMulticastResponse.class,
    MinRatingConfigResponse.class,
    UpdateMinRatingRequest.class,
    MovieTableRowResponse.class,
    PagedMoviesResponse.class,
    LogEntry.class,
    MovieResponse.class,
    MovieResponse.Data.class,
    MovieResponse.Movie.class,
    MovieDetailsResponse.class,
    MovieDetailsResponse.Data.class,
    MovieDetailsResponse.Movie.class,
    Message.class,
    Notification.class,
    AndroidConfig.class,
    AndroidNotification.class,
    ApnsConfig.class,
    Aps.class,
    ApsAlert.class,
    WebpushConfig.class,
    FcmOptions.class,
    MessagingServiceResponse.class,
    MessagingServiceErrorResponse.class
})
public class NativeHintsConfig {
}
