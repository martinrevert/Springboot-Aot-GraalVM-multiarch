package ar.com.martinrevert.movienotifier.service;

import ar.com.martinrevert.movienotifier.model.Subscription;
import ar.com.martinrevert.movienotifier.repository.SubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Service
public class SubscriptionService {

    private static final Logger logger = LoggerFactory.getLogger(SubscriptionService.class);
    static final int MAX_TOKEN_LENGTH = 255;

    private final SubscriptionRepository subscriptionRepository;
    private final Clock clock;

    /**
     * Creates the subscription service with an explicit clock.
     *
     * @param subscriptionRepository repository for subscription persistence
     * @param clock clock used to timestamp new subscriptions
     */
    @Autowired
    public SubscriptionService(SubscriptionRepository subscriptionRepository, Clock clock) {
        this.subscriptionRepository = subscriptionRepository;
        this.clock = clock;
    }

    /**
     * Convenience constructor defaulting to UTC system clock (useful in unit tests).
     *
     * @param subscriptionRepository repository for subscription persistence
     */
    public SubscriptionService(SubscriptionRepository subscriptionRepository) {
        this(subscriptionRepository, Clock.systemUTC());
    }

    /**
     * Subscribes a registration token, returning existing data if token is already present.
     *
     * @param registrationToken FCM registration token
     * @return persisted or existing subscription
     */
    public Subscription subscribe(String registrationToken) {
        String normalizedToken = normalizeToken(registrationToken);
        Optional<Subscription> existingSubscription = subscriptionRepository.findByRegistrationToken(normalizedToken);
        if (existingSubscription.isPresent()) {
            logger.info("Registration token already exists: {}", Subscription.maskToken(normalizedToken));
            return existingSubscription.get();
        }

        Subscription newSubscription = new Subscription(normalizedToken, LocalDateTime.now(clock));
        try {
            Subscription savedSubscription = subscriptionRepository.saveAndFlush(newSubscription);
            logger.info("New subscription added: id={} token={}",
                savedSubscription.getId(), Subscription.maskToken(normalizedToken));
            return savedSubscription;
        } catch (DataIntegrityViolationException e) {
            // Another request inserted the same token first. Treat as idempotent success.
            return subscriptionRepository.findByRegistrationToken(normalizedToken)
                .map(subscription -> {
                    logger.info("Registration token already existed after concurrent insert: {}",
                        Subscription.maskToken(normalizedToken));
                    return subscription;
                })
                .orElseThrow(() -> e);
        }
    }

    /**
     * Unsubscribes a registration token when present.
     *
     * @param registrationToken FCM registration token
     */
    @Transactional
    public void unsubscribe(String registrationToken) {
        String normalizedToken = normalizeToken(registrationToken);
        subscriptionRepository.findByRegistrationToken(normalizedToken).ifPresent(subscription -> {
            subscriptionRepository.delete(subscription);
            logger.info("Subscription removed: {}", Subscription.maskToken(normalizedToken));
        });
    }

    /**
     * Removes multiple registration tokens in a single bulk query.
     *
     * @param registrationTokens tokens to delete
     */
    @Transactional
    public void unsubscribeAll(Collection<String> registrationTokens) {
        if (registrationTokens == null || registrationTokens.isEmpty()) {
            return;
        }
        List<String> validTokens = registrationTokens.stream()
            .filter(token -> token != null && !token.isBlank())
            .distinct()
            .toList();
        if (validTokens.isEmpty()) {
            return;
        }
        int deleted = subscriptionRepository.deleteByRegistrationTokenIn(validTokens);
        logger.warn("Bulk removed {} invalid subscription(s) after FCM rejection.", deleted);
    }

    /**
     * Returns all currently stored subscriptions.
     *
     * @return list of subscriptions
     */
    @Transactional(readOnly = true)
    public List<Subscription> getAllSubscriptions() {
        return subscriptionRepository.findAll();
    }

    /**
     * Validates a token and keeps its original contents intact.
     *
     * @param registrationToken raw registration token
     * @return validated token
     */
    private String normalizeToken(String registrationToken) {
        if (registrationToken == null || registrationToken.isBlank()) {
            throw new IllegalArgumentException("FCM registration token must not be null or blank");
        }
        if (registrationToken.length() > MAX_TOKEN_LENGTH) {
            throw new IllegalArgumentException("FCM registration token exceeds maximum length of " + MAX_TOKEN_LENGTH);
        }
        // Keep token unchanged to preserve exact bytes received from the client.
        return registrationToken;
    }
}
