package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.model.MulticastDelivery;
import ar.com.martinrevert.movienotifier.model.Subscription;
import ar.com.martinrevert.movienotifier.repository.MulticastDeliveryRepository;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.AndroidNotification;
import com.google.firebase.messaging.ApnsConfig;
import com.google.firebase.messaging.Aps;
import com.google.firebase.messaging.ApsAlert;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.MulticastMessage;
import com.google.firebase.messaging.Notification;
import com.google.firebase.messaging.SendResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@Service
public class NotificationService {

    private static final Logger logger = LoggerFactory.getLogger(NotificationService.class);
    static final int FCM_MULTICAST_BATCH_SIZE = 500;
    private static final int MAX_ERROR_SUMMARY_LENGTH = 500;

    private final SubscriptionService subscriptionService;
    private final FirebaseMessaging firebaseMessaging;
    private final MulticastDeliveryRepository multicastDeliveryRepository;
    private final Clock clock;

    /**
     * Creates the notification service with subscription access, Firebase messaging client, and delivery history storage.
     *
     * @param subscriptionService service used to load and remove subscriptions
     * @param firebaseMessaging Firebase Admin client used to send messages
     * @param multicastDeliveryRepository repository used to persist multicast delivery summaries
     * @param clock clock used to timestamp deliveries
     */
    @Autowired
    public NotificationService(
        SubscriptionService subscriptionService,
        FirebaseMessaging firebaseMessaging,
        MulticastDeliveryRepository multicastDeliveryRepository,
        Clock clock
    ) {
        this.subscriptionService = subscriptionService;
        this.firebaseMessaging = firebaseMessaging;
        this.multicastDeliveryRepository = multicastDeliveryRepository;
        this.clock = clock;
    }

    /**
     * Convenience constructor without delivery persistence (useful in existing unit tests).
     */
    public NotificationService(SubscriptionService subscriptionService, FirebaseMessaging firebaseMessaging) {
        this(subscriptionService, firebaseMessaging, null, Clock.systemUTC());
    }

    /**
     * Sends a movie notification to all currently subscribed tokens using FCM multicast batches.
     * Invalid tokens are removed in bulk when Firebase reports terminal token errors, and a delivery
     * summary is persisted for the operational dashboard.
     *
     * @param title movie title
     * @param movieId movie identifier
     * @param posterUrl poster image URL
     * @param genres movie genres
     * @param country movie country
     * @param rating movie rating
     */
    public void sendMovieNotification(String title, Integer movieId, String posterUrl, List<String> genres, String country, Double rating) {
        long startNanos = System.nanoTime();
        String resolvedTitle = normalizeTitle(title);
        String resolvedMovieId = normalizeMovieId(movieId);
        String resolvedPosterUrl = normalizePosterUrl(posterUrl);
        String resolvedGenres = normalizeGenres(genres);
        String resolvedCountry = normalizeCountry(country);
        String resolvedRating = normalizeRating(rating);
        String resolvedBody = buildNotificationBody(resolvedGenres, resolvedCountry, resolvedRating);

        List<Subscription> subscriptions = subscriptionService.getAllSubscriptions();
        if (subscriptions.isEmpty()) {
            logger.info("No subscribers found to send notification for movie: {}", resolvedTitle);
            recordDelivery(movieId, resolvedTitle, resolvedPosterUrl, rating, resolvedGenres, resolvedCountry,
                0, 0, 0, 0, 0, elapsedMs(startNanos), MulticastDelivery.STATUS_NO_SUBSCRIBERS, null);
            return;
        }

        List<String> validTokens = new ArrayList<>(subscriptions.size());
        for (Subscription subscription : subscriptions) {
            String token = validateToken(subscription.getRegistrationToken());
            if (token == null) {
                logger.warn("Skipping subscription id={} due to blank registration token.", subscription.getId());
                continue;
            }
            validTokens.add(token);
        }

        if (validTokens.isEmpty()) {
            logger.info("No valid registration tokens found for movie: {}", resolvedTitle);
            recordDelivery(movieId, resolvedTitle, resolvedPosterUrl, rating, resolvedGenres, resolvedCountry,
                0, 0, 0, 0, 0, elapsedMs(startNanos), MulticastDelivery.STATUS_NO_SUBSCRIBERS, null);
            return;
        }

        logger.info("Sending notification for movie '{}' to {} subscriber(s).", resolvedTitle, validTokens.size());

        List<String> invalidTokens = new ArrayList<>();
        int totalSuccess = 0;
        int totalFailure = 0;
        int batchCount = 0;
        String firstError = null;
        try {
            for (int start = 0; start < validTokens.size(); start += FCM_MULTICAST_BATCH_SIZE) {
                int end = Math.min(start + FCM_MULTICAST_BATCH_SIZE, validTokens.size());
                List<String> batchTokens = validTokens.subList(start, end);
                batchCount++;

                MulticastMessage message = buildMulticastMessage(
                    resolvedTitle,
                    resolvedBody,
                    resolvedMovieId,
                    resolvedPosterUrl,
                    resolvedGenres,
                    resolvedCountry,
                    resolvedRating,
                    batchTokens
                );

                try {
                    BatchResponse batchResponse = firebaseMessaging.sendEachForMulticast(message);
                    totalSuccess += batchResponse.getSuccessCount();
                    totalFailure += batchResponse.getFailureCount();
                    logger.info(
                        "FCM multicast batch completed for '{}': success={} failure={}",
                        resolvedTitle,
                        batchResponse.getSuccessCount(),
                        batchResponse.getFailureCount()
                    );

                    if (batchResponse.getFailureCount() > 0) {
                        List<SendResponse> responses = batchResponse.getResponses();
                        int limit = Math.min(responses.size(), batchTokens.size());
                        for (int i = 0; i < limit; i++) {
                            SendResponse sendResponse = responses.get(i);
                            if (!sendResponse.isSuccessful()) {
                                String failedToken = batchTokens.get(i);
                                FirebaseMessagingException ex = sendResponse.getException();
                                if (ex != null) {
                                    if (firstError == null) {
                                        firstError = ex.getMessage();
                                    }
                                    logger.error("Failed to send message to token {}: {}",
                                        Subscription.maskToken(failedToken), ex.getMessage());
                                    if (shouldDeleteSubscription(ex)) {
                                        invalidTokens.add(failedToken);
                                    }
                                } else {
                                    if (firstError == null) {
                                        firstError = "Unknown FCM send error";
                                    }
                                    logger.error("Failed to send message to token {}: unknown error",
                                        Subscription.maskToken(failedToken));
                                }
                            }
                        }
                    }
                } catch (FirebaseMessagingException e) {
                    totalFailure += batchTokens.size();
                    if (firstError == null) {
                        firstError = e.getMessage();
                    }
                    logger.error("Failed to send FCM multicast batch for '{}': {}", resolvedTitle, e.getMessage());
                }
            }
        } catch (RuntimeException e) {
            totalFailure = Math.max(totalFailure, validTokens.size() - totalSuccess);
            if (firstError == null) {
                firstError = e.getMessage();
            }
            throw e;
        } finally {
            int removedCount = 0;
            if (!invalidTokens.isEmpty()) {
                try {
                    subscriptionService.unsubscribeAll(invalidTokens);
                    removedCount = invalidTokens.size();
                } catch (RuntimeException e) {
                    logger.error("Failed to remove {} invalid subscription(s)", invalidTokens.size(), e);
                }
            }

            String status = resolveDeliveryStatus(validTokens.size(), totalSuccess, totalFailure);
            recordDelivery(
                movieId,
                resolvedTitle,
                resolvedPosterUrl,
                rating,
                resolvedGenres,
                resolvedCountry,
                validTokens.size(),
                totalSuccess,
                totalFailure,
                removedCount,
                batchCount,
                elapsedMs(startNanos),
                status,
                firstError
            );
        }
    }

    private void recordDelivery(
        Integer movieId,
        String movieTitle,
        String posterUrl,
        Double rating,
        String genres,
        String country,
        int totalTargets,
        int successCount,
        int failureCount,
        int invalidTokensRemoved,
        int batchCount,
        long durationMs,
        String status,
        String errorSummary
    ) {
        if (multicastDeliveryRepository == null) {
            return;
        }
        try {
            MulticastDelivery delivery = new MulticastDelivery();
            delivery.setMovieId(movieId);
            delivery.setMovieTitle(truncate(movieTitle, 255));
            delivery.setPosterUrl(truncate(posterUrl, 512));
            delivery.setRating(rating);
            delivery.setGenres(truncate(genres, 255));
            delivery.setCountry(truncate(country, 128));
            delivery.setSentAt(LocalDateTime.now(clock));
            delivery.setTotalTargets(totalTargets);
            delivery.setSuccessCount(successCount);
            delivery.setFailureCount(failureCount);
            delivery.setInvalidTokensRemoved(invalidTokensRemoved);
            delivery.setBatchCount(batchCount);
            delivery.setDurationMs(durationMs);
            delivery.setStatus(status);
            delivery.setErrorSummary(truncate(errorSummary, MAX_ERROR_SUMMARY_LENGTH));
            multicastDeliveryRepository.save(delivery);
        } catch (RuntimeException e) {
            logger.warn("Could not persist multicast delivery record for '{}': {}", movieTitle, e.getMessage());
        }
    }

    private static String resolveDeliveryStatus(int totalTargets, int successCount, int failureCount) {
        if (totalTargets == 0) {
            return MulticastDelivery.STATUS_NO_SUBSCRIBERS;
        }
        if (failureCount == 0 && successCount > 0) {
            return MulticastDelivery.STATUS_SUCCESS;
        }
        if (successCount > 0) {
            return MulticastDelivery.STATUS_PARTIAL;
        }
        return MulticastDelivery.STATUS_FAILED;
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    /**
     * Builds a platform-aware FCM multicast message with notification and data payloads.
     */
    private MulticastMessage buildMulticastMessage(
        String title,
        String body,
        String movieId,
        String posterUrl,
        String genres,
        String country,
        String rating,
        List<String> tokens
    ) {
        Notification.Builder notificationBuilder = Notification.builder()
            .setTitle(title)
            .setBody(body);

        AndroidNotification.Builder androidNotificationBuilder = AndroidNotification.builder()
            .setTitle(title)
            .setBody(body);

        if (posterUrl != null) {
            notificationBuilder.setImage(posterUrl);
            androidNotificationBuilder.setImage(posterUrl);
        }

        return MulticastMessage.builder()
            .addAllTokens(tokens)
            .setNotification(notificationBuilder.build())
            .putData("title", title)
            .putData("body", body)
            .putData("id", movieId)
            .putData("posterUrl", defaultString(posterUrl))
            .putData("genres", genres)
            .putData("country", country)
            .putData("rating", rating)
            .setAndroidConfig(AndroidConfig.builder()
                .setPriority(AndroidConfig.Priority.HIGH)
                .setNotification(androidNotificationBuilder.build())
                .build())
            .setApnsConfig(ApnsConfig.builder()
                .putHeader("apns-priority", "10")
                .putHeader("apns-push-type", "alert")
                .setAps(Aps.builder()
                    .setAlert(ApsAlert.builder()
                        .setTitle(title)
                        .setBody(body)
                        .build())
                    .setSound("default")
                    .build())
                .build())
            .build();
    }

    private String normalizeTitle(String title) {
        if (title == null || title.isBlank()) {
            return "New movie";
        }
        return title;
    }

    private String buildNotificationBody(String genres, String country, String rating) {
        return "Genres: " + genres + " | Country: " + country + " | Rating: " + rating;
    }

    private String normalizeMovieId(Integer movieId) {
        return movieId == null ? "" : String.valueOf(movieId);
    }

    private String normalizePosterUrl(String posterUrl) {
        if (posterUrl == null || posterUrl.isBlank()) {
            return null;
        }
        return posterUrl;
    }

    private String normalizeGenres(List<String> genres) {
        if (genres == null || genres.isEmpty()) {
            return "Unknown";
        }
        String joined = genres.stream()
            .filter(value -> value != null && !value.isBlank())
            .collect(Collectors.joining(", "));
        return joined.isBlank() ? "Unknown" : joined;
    }

    private String normalizeCountry(String country) {
        if (country == null || country.isBlank()) {
            return "Unknown";
        }
        return country;
    }

    private String normalizeRating(Double rating) {
        if (rating == null) {
            return "N/A";
        }
        return String.format(Locale.US, "%.1f", rating);
    }

    private String defaultString(String value) {
        return value == null ? "" : value;
    }

    private String validateToken(String token) {
        if (token == null) {
            return null;
        }
        // Keep token unchanged to preserve exact bytes received from the client.
        return token.isBlank() ? null : token;
    }

    private boolean shouldDeleteSubscription(FirebaseMessagingException exception) {
        MessagingErrorCode messagingErrorCode = exception.getMessagingErrorCode();
        if (messagingErrorCode == MessagingErrorCode.UNREGISTERED || messagingErrorCode == MessagingErrorCode.SENDER_ID_MISMATCH) {
            return true;
        }

        if (messagingErrorCode == MessagingErrorCode.INVALID_ARGUMENT) {
            return looksLikeInvalidToken(exception);
        }

        var errorCode = exception.getErrorCode();
        if (errorCode == null) {
            return false;
        }

        String normalized = errorCode.name().toUpperCase(Locale.ROOT).replace('-', '_');
        return normalized.equals("UNREGISTERED") || normalized.equals("REGISTRATION_TOKEN_NOT_REGISTERED");
    }

    private boolean looksLikeInvalidToken(FirebaseMessagingException exception) {
        String message = exception.getMessage();
        if (message == null) {
            return false;
        }

        String normalized = message.toLowerCase(Locale.ROOT);
        return normalized.contains("registration token")
            || normalized.contains("not a valid fcm registration token")
            || normalized.contains("requested entity was not found");
    }
}
