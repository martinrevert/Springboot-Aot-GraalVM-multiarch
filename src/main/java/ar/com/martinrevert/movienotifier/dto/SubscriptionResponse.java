package ar.com.martinrevert.movienotifier.dto;

import ar.com.martinrevert.movienotifier.model.Subscription;

import java.time.LocalDateTime;

public record SubscriptionResponse(
    Long id,
    String registrationToken,
    LocalDateTime subscribedAt
) {
    /**
     * Maps a {@link Subscription} entity to its REST DTO.
     *
     * @param subscription persisted subscription entity
     * @return response DTO
     */
    public static SubscriptionResponse from(Subscription subscription) {
        return new SubscriptionResponse(
            subscription.getId(),
            subscription.getRegistrationToken(),
            subscription.getSubscribedAt()
        );
    }
}
