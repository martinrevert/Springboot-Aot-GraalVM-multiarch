package ar.com.martinrevert.movienotifier.repository;

import ar.com.martinrevert.movienotifier.model.Subscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;

@Repository
public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {
    /**
     * Finds a subscription by its registration token.
     *
     * @param registrationToken FCM registration token
     * @return optional subscription matching the token
     */
    Optional<Subscription> findByRegistrationToken(String registrationToken);

    /**
     * Deletes all subscriptions whose registration token belongs to {@code registrationTokens}.
     *
     * @param registrationTokens collection of registration tokens to delete
     * @return number of deleted rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Subscription s where s.registrationToken in :tokens")
    int deleteByRegistrationTokenIn(@Param("tokens") Collection<String> registrationTokens);
}
