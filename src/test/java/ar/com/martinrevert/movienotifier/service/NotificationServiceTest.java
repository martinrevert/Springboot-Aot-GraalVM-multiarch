package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.model.MulticastDelivery;
import ar.com.martinrevert.movienotifier.model.Subscription;
import ar.com.martinrevert.movienotifier.repository.MulticastDeliveryRepository;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.MulticastMessage;
import com.google.firebase.messaging.SendResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-02T14:00:00Z"), ZoneOffset.UTC);

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private FirebaseMessaging firebaseMessaging;

    @Mock
    private MulticastDeliveryRepository multicastDeliveryRepository;

    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        notificationService = new NotificationService(subscriptionService, firebaseMessaging);
    }

    @Test
    void sendMovieNotificationSkipsWhenNoSubscriptions() throws Exception {
        when(subscriptionService.getAllSubscriptions()).thenReturn(List.of());

        notificationService.sendMovieNotification("Movie", null, null, null, null, null);

        verify(firebaseMessaging, never()).sendEachForMulticast(any());
    }

    @Test
    void sendMovieNotificationRemovesSubscriptionForUnregisteredToken() throws Exception {
        Subscription subscription = new Subscription("dead-token");
        FirebaseMessagingException exception = mock(FirebaseMessagingException.class);
        when(exception.getMessagingErrorCode()).thenReturn(MessagingErrorCode.UNREGISTERED);

        BatchResponse batchResponse = mockFailureBatchResponse(exception);
        when(subscriptionService.getAllSubscriptions()).thenReturn(List.of(subscription));
        when(firebaseMessaging.sendEachForMulticast(any())).thenReturn(batchResponse);

        notificationService.sendMovieNotification("Movie", null, null, null, null, null);

        verify(subscriptionService).unsubscribeAll(List.of("dead-token"));
    }

    @Test
    void sendMovieNotificationKeepsSubscriptionForTransientError() throws Exception {
        Subscription subscription = new Subscription("temporary-token");
        FirebaseMessagingException exception = mock(FirebaseMessagingException.class);
        when(exception.getMessagingErrorCode()).thenReturn(MessagingErrorCode.UNAVAILABLE);

        BatchResponse batchResponse = mockFailureBatchResponse(exception);
        when(subscriptionService.getAllSubscriptions()).thenReturn(List.of(subscription));
        when(firebaseMessaging.sendEachForMulticast(any())).thenReturn(batchResponse);

        notificationService.sendMovieNotification("Movie", null, null, null, null, null);

        verify(subscriptionService, never()).unsubscribeAll(anyCollection());
    }

    @Test
    void sendMovieNotificationRemovesSubscriptionWhenInvalidArgumentMentionsToken() throws Exception {
        Subscription subscription = new Subscription("broken-token");
        FirebaseMessagingException exception = mock(FirebaseMessagingException.class);
        when(exception.getMessagingErrorCode()).thenReturn(MessagingErrorCode.INVALID_ARGUMENT);
        when(exception.getMessage()).thenReturn("The registration token is not a valid FCM registration token");

        BatchResponse batchResponse = mockFailureBatchResponse(exception);
        when(subscriptionService.getAllSubscriptions()).thenReturn(List.of(subscription));
        when(firebaseMessaging.sendEachForMulticast(any())).thenReturn(batchResponse);

        notificationService.sendMovieNotification("Movie", null, null, null, null, null);

        verify(subscriptionService).unsubscribeAll(List.of("broken-token"));
    }

    @Test
    void sendMovieNotificationSkipsBlankTokens() throws Exception {
        Subscription blank = new Subscription("   ");
        blank.setId(1L);
        Subscription nullToken = new Subscription(null);
        nullToken.setId(2L);
        Subscription valid = new Subscription("valid-token");
        valid.setId(3L);

        BatchResponse batchResponse = mockSuccessBatchResponse(1);
        when(subscriptionService.getAllSubscriptions()).thenReturn(List.of(blank, nullToken, valid));
        when(firebaseMessaging.sendEachForMulticast(any())).thenReturn(batchResponse);

        notificationService.sendMovieNotification("Movie", null, null, null, null, null);

        ArgumentCaptor<MulticastMessage> captor = ArgumentCaptor.forClass(MulticastMessage.class);
        verify(firebaseMessaging, times(1)).sendEachForMulticast(captor.capture());
        assertEquals(List.of("valid-token"), extractTokens(captor.getValue()));
    }

    @Test
    void sendMovieNotificationChunksBatchesAt500Tokens() throws Exception {
        List<Subscription> subscriptions = new ArrayList<>(501);
        for (int i = 0; i < 501; i++) {
            subscriptions.add(new Subscription("token-" + i));
        }

        BatchResponse firstBatch = mockSuccessBatchResponse(500);
        BatchResponse secondBatch = mockSuccessBatchResponse(1);
        when(subscriptionService.getAllSubscriptions()).thenReturn(subscriptions);
        when(firebaseMessaging.sendEachForMulticast(any())).thenReturn(firstBatch, secondBatch);

        notificationService.sendMovieNotification("Movie", 10, null, List.of("Action"), "US", 8.0);

        ArgumentCaptor<MulticastMessage> captor = ArgumentCaptor.forClass(MulticastMessage.class);
        verify(firebaseMessaging, times(2)).sendEachForMulticast(captor.capture());
        assertEquals(500, extractTokens(captor.getAllValues().get(0)).size());
        assertEquals(1, extractTokens(captor.getAllValues().get(1)).size());
    }

    @Test
    void sendMovieNotificationStillCleansUpInvalidTokensWhenLaterBatchThrowsRuntimeException() throws Exception {
        List<Subscription> subscriptions = new ArrayList<>(501);
        for (int i = 0; i < 501; i++) {
            subscriptions.add(new Subscription("token-" + i));
        }

        FirebaseMessagingException unregistered = mock(FirebaseMessagingException.class);
        when(unregistered.getMessagingErrorCode()).thenReturn(MessagingErrorCode.UNREGISTERED);
        BatchResponse firstBatch = mockFailureBatchResponse(unregistered);

        when(subscriptionService.getAllSubscriptions()).thenReturn(subscriptions);
        when(firebaseMessaging.sendEachForMulticast(any()))
            .thenReturn(firstBatch)
            .thenThrow(new RuntimeException("Unexpected transport error"));

        org.junit.jupiter.api.Assertions.assertThrows(
            RuntimeException.class,
            () -> notificationService.sendMovieNotification("Movie", 10, null, List.of("Action"), "US", 8.0)
        );

        verify(subscriptionService).unsubscribeAll(List.of("token-0"));
    }

    @Test
    void sendMovieNotificationBuildsNotificationAndDataPayload() throws Exception {
        Subscription valid = new Subscription("valid-token");
        BatchResponse batchResponse = mockSuccessBatchResponse(1);
        when(subscriptionService.getAllSubscriptions()).thenReturn(List.of(valid));
        when(firebaseMessaging.sendEachForMulticast(any())).thenReturn(batchResponse);

        notificationService.sendMovieNotification(
            "Movie",
            12345,
            "https://img.example/poster.jpg",
            List.of("Action", "Drama"),
            "Argentina",
            8.7
        );

        ArgumentCaptor<MulticastMessage> messageCaptor = ArgumentCaptor.forClass(MulticastMessage.class);
        verify(firebaseMessaging).sendEachForMulticast(messageCaptor.capture());
        MulticastMessage sentMessage = messageCaptor.getValue();
        assertEquals(List.of("valid-token"), extractTokens(sentMessage));
        Map<String, String> data = extractData(sentMessage);
        assertEquals("Movie", data.get("title"));
        assertEquals("Genres: Action, Drama | Country: Argentina | Rating: 8.7", data.get("body"));
        assertEquals("12345", data.get("id"));
        assertEquals("https://img.example/poster.jpg", data.get("posterUrl"));
        assertEquals("Action, Drama", data.get("genres"));
        assertEquals("Argentina", data.get("country"));
        assertEquals("8.7", data.get("rating"));

        Object notification = extractNotification(sentMessage);
        assertEquals("Movie", extractStringField(notification, "title"));
        assertEquals("Genres: Action, Drama | Country: Argentina | Rating: 8.7", extractStringField(notification, "body"));
        assertEquals("https://img.example/poster.jpg", extractStringField(notification, "image"));
    }

    @Test
    void recordsNoSubscribersDeliverySummary() {
        NotificationService serviceWithRepo = new NotificationService(
            subscriptionService, firebaseMessaging, multicastDeliveryRepository, FIXED_CLOCK
        );
        when(subscriptionService.getAllSubscriptions()).thenReturn(List.of());

        serviceWithRepo.sendMovieNotification("Movie", 42, null, List.of("Drama"), "US", 7.5);

        ArgumentCaptor<MulticastDelivery> captor = ArgumentCaptor.forClass(MulticastDelivery.class);
        verify(multicastDeliveryRepository).save(captor.capture());
        MulticastDelivery saved = captor.getValue();
        assertEquals(MulticastDelivery.STATUS_NO_SUBSCRIBERS, saved.getStatus());
        assertEquals(0, saved.getTotalTargets());
        assertEquals(0, saved.getFailureCount());
    }

    @Test
    void recordsPartialStatusAndAccurateFailureCountWhenLaterBatchThrowsRuntimeException() throws Exception {
        NotificationService serviceWithRepo = new NotificationService(
            subscriptionService, firebaseMessaging, multicastDeliveryRepository, FIXED_CLOCK
        );
        List<Subscription> subscriptions = new ArrayList<>(501);
        for (int i = 0; i < 501; i++) {
            subscriptions.add(new Subscription("token-" + i));
        }

        BatchResponse firstBatch = mockSuccessBatchResponse(500);
        when(subscriptionService.getAllSubscriptions()).thenReturn(subscriptions);
        when(firebaseMessaging.sendEachForMulticast(any()))
            .thenReturn(firstBatch)
            .thenThrow(new RuntimeException("Transport reset"));

        org.junit.jupiter.api.Assertions.assertThrows(
            RuntimeException.class,
            () -> serviceWithRepo.sendMovieNotification("Movie", 10, null, List.of("Action"), "US", 8.0)
        );

        ArgumentCaptor<MulticastDelivery> captor = ArgumentCaptor.forClass(MulticastDelivery.class);
        verify(multicastDeliveryRepository).save(captor.capture());
        MulticastDelivery saved = captor.getValue();
        assertEquals(MulticastDelivery.STATUS_PARTIAL, saved.getStatus());
        assertEquals(501, saved.getTotalTargets());
        assertEquals(500, saved.getSuccessCount());
        assertEquals(1, saved.getFailureCount());
        assertEquals("Transport reset", saved.getErrorSummary());
    }

    @Test
    void recordsFailedStatusAndFullFailureCountWhenFirstBatchThrowsRuntimeException() throws Exception {
        NotificationService serviceWithRepo = new NotificationService(
            subscriptionService, firebaseMessaging, multicastDeliveryRepository, FIXED_CLOCK
        );
        when(subscriptionService.getAllSubscriptions()).thenReturn(List.of(new Subscription("tok-1"), new Subscription("tok-2")));
        when(firebaseMessaging.sendEachForMulticast(any())).thenThrow(new RuntimeException("FCM down"));

        org.junit.jupiter.api.Assertions.assertThrows(
            RuntimeException.class,
            () -> serviceWithRepo.sendMovieNotification("Movie", 11, null, List.of("Sci-Fi"), "US", 8.5)
        );

        ArgumentCaptor<MulticastDelivery> captor = ArgumentCaptor.forClass(MulticastDelivery.class);
        verify(multicastDeliveryRepository).save(captor.capture());
        MulticastDelivery saved = captor.getValue();
        assertEquals(MulticastDelivery.STATUS_FAILED, saved.getStatus());
        assertEquals(2, saved.getTotalTargets());
        assertEquals(0, saved.getSuccessCount());
        assertEquals(2, saved.getFailureCount());
        assertEquals("FCM down", saved.getErrorSummary());
    }

    private BatchResponse mockSuccessBatchResponse(int count) {
        BatchResponse batchResponse = mock(BatchResponse.class);
        when(batchResponse.getSuccessCount()).thenReturn(count);
        when(batchResponse.getFailureCount()).thenReturn(0);
        return batchResponse;
    }

    private BatchResponse mockFailureBatchResponse(FirebaseMessagingException exception) {
        SendResponse sendResponse = mock(SendResponse.class);
        when(sendResponse.isSuccessful()).thenReturn(false);
        when(sendResponse.getException()).thenReturn(exception);

        BatchResponse batchResponse = mock(BatchResponse.class);
        when(batchResponse.getSuccessCount()).thenReturn(0);
        when(batchResponse.getFailureCount()).thenReturn(1);
        when(batchResponse.getResponses()).thenReturn(List.of(sendResponse));
        return batchResponse;
    }

    @SuppressWarnings("unchecked")
    private List<String> extractTokens(MulticastMessage message) throws Exception {
        Field field = MulticastMessage.class.getDeclaredField("tokens");
        field.setAccessible(true);
        return (List<String>) field.get(message);
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> extractData(MulticastMessage message) throws Exception {
        Field field = MulticastMessage.class.getDeclaredField("data");
        field.setAccessible(true);
        return (Map<String, String>) field.get(message);
    }

    private Object extractNotification(MulticastMessage message) throws Exception {
        Field field = MulticastMessage.class.getDeclaredField("notification");
        field.setAccessible(true);
        return field.get(message);
    }

    private String extractStringField(Object object, String fieldName) throws Exception {
        Field field = object.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return (String) field.get(object);
    }
}
