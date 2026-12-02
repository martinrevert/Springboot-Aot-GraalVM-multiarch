package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.model.Subscription;
import ar.com.martinrevert.movienotifier.repository.SubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SubscriptionServiceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    @Mock
    private SubscriptionRepository subscriptionRepository;

    private SubscriptionService subscriptionService;

    @BeforeEach
    void setUp() {
        subscriptionService = new SubscriptionService(subscriptionRepository, FIXED_CLOCK);
    }

    @Test
    void subscribeReturnsExistingSubscriptionWhenTokenAlreadyExists() {
        Subscription existing = new Subscription("token-1");
        existing.setId(10L);

        when(subscriptionRepository.findByRegistrationToken("token-1")).thenReturn(Optional.of(existing));

        Subscription result = subscriptionService.subscribe("token-1");

        assertSame(existing, result);
        verify(subscriptionRepository, never()).saveAndFlush(any(Subscription.class));
    }

    @Test
    void subscribeSavesAndReturnsSubscriptionWhenTokenIsNew() {
        Subscription saved = new Subscription("token-2");
        saved.setId(11L);

        when(subscriptionRepository.findByRegistrationToken("token-2")).thenReturn(Optional.empty());
        when(subscriptionRepository.saveAndFlush(any(Subscription.class))).thenReturn(saved);

        Subscription result = subscriptionService.subscribe("token-2");

        assertSame(saved, result);
        verify(subscriptionRepository).saveAndFlush(any(Subscription.class));
    }

    @Test
    void subscribeReturnsExistingSubscriptionWhenConcurrentInsertHappens() {
        Subscription existing = new Subscription("token-3");
        existing.setId(12L);

        when(subscriptionRepository.findByRegistrationToken("token-3"))
            .thenReturn(Optional.empty())
            .thenReturn(Optional.of(existing));
        when(subscriptionRepository.saveAndFlush(any(Subscription.class)))
            .thenThrow(new DataIntegrityViolationException("Duplicate key"));

        Subscription result = subscriptionService.subscribe("token-3");

        assertSame(existing, result);
        verify(subscriptionRepository).saveAndFlush(any(Subscription.class));
    }

    @Test
    void subscribeRethrowsIntegrityErrorWhenTokenStillCannotBeLoaded() {
        DataIntegrityViolationException expected = new DataIntegrityViolationException("Duplicate key");

        when(subscriptionRepository.findByRegistrationToken("token-4")).thenReturn(Optional.empty());
        when(subscriptionRepository.saveAndFlush(any(Subscription.class))).thenThrow(expected);

        DataIntegrityViolationException thrown = assertThrows(
            DataIntegrityViolationException.class,
            () -> subscriptionService.subscribe("token-4")
        );

        assertEquals(expected, thrown);
    }

    @Test
    void subscribeRejectsBlankAndOversizedTokens() {
        assertThrows(IllegalArgumentException.class, () -> subscriptionService.subscribe("   "));
        assertThrows(IllegalArgumentException.class, () -> subscriptionService.subscribe("a".repeat(SubscriptionService.MAX_TOKEN_LENGTH + 1)));
    }

    @Test
    void unsubscribeAllDeletesDistinctNonBlankTokensInBatch() {
        when(subscriptionRepository.deleteByRegistrationTokenIn(List.of("token-a", "token-b"))).thenReturn(2);

        subscriptionService.unsubscribeAll(List.of("token-a", "token-a", "  ", "token-b"));

        verify(subscriptionRepository).deleteByRegistrationTokenIn(List.of("token-a", "token-b"));
    }

    @Test
    void unsubscribeAllSkipsRepositoryWhenEmpty() {
        subscriptionService.unsubscribeAll(List.of());

        verify(subscriptionRepository, never()).deleteByRegistrationTokenIn(anyCollection());
    }

    @Test
    void subscriptionToStringMasksToken() {
        String rawToken = "fcm_secret_token_1234567890_abcdef";
        Subscription subscription = new Subscription(rawToken);
        String rendered = subscription.toString();

        assertFalse(rendered.contains(rawToken));
        assertTrue(rendered.contains("fcm_secr...cdef"));
        assertEquals("null", Subscription.maskToken(null));
        assertEquals("***", Subscription.maskToken("short-token"));
    }
}
