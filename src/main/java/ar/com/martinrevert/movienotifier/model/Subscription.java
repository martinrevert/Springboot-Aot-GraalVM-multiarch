package ar.com.martinrevert.movienotifier.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Entity
@Table(name = "subscriptions")
public class Subscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 255)
    private String registrationToken;

    @Column(nullable = false)
    private LocalDateTime subscribedAt;

    /**
     * Creates an empty subscription and sets current UTC timestamp.
     */
    public Subscription() {
        this.subscribedAt = LocalDateTime.now(ZoneOffset.UTC);
    }

    /**
     * Creates a subscription with token and current UTC timestamp.
     *
     * @param registrationToken FCM registration token
     */
    public Subscription(String registrationToken) {
        this(registrationToken, LocalDateTime.now(ZoneOffset.UTC));
    }

    /**
     * Creates a subscription with token and explicit timestamp.
     *
     * @param registrationToken FCM registration token
     * @param subscribedAt subscription timestamp (UTC)
     */
    public Subscription(String registrationToken, LocalDateTime subscribedAt) {
        this.registrationToken = registrationToken;
        this.subscribedAt = subscribedAt;
    }

    /**
     * Gets the subscription identifier.
     *
     * @return subscription id
     */
    public Long getId() {
        return id;
    }

    /**
     * Sets the subscription identifier.
     *
     * @param id subscription id
     */
    public void setId(Long id) {
        this.id = id;
    }

    /**
     * Gets the registration token.
     *
     * @return FCM registration token
     */
    public String getRegistrationToken() {
        return registrationToken;
    }

    /**
     * Sets the registration token.
     *
     * @param registrationToken FCM registration token
     */
    public void setRegistrationToken(String registrationToken) {
        this.registrationToken = registrationToken;
    }

    /**
     * Gets subscription timestamp.
     *
     * @return subscription creation time
     */
    public LocalDateTime getSubscribedAt() {
        return subscribedAt;
    }

    /**
     * Sets subscription timestamp.
     *
     * @param subscribedAt subscription creation time
     */
    public void setSubscribedAt(LocalDateTime subscribedAt) {
        this.subscribedAt = subscribedAt;
    }

    /**
     * Returns debug-friendly subscription representation with masked token.
     *
     * @return string representation
     */
    @Override
    public String toString() {
        return "Subscription{" +
               "id=" + id +
               ", registrationToken='" + maskToken(registrationToken) + '\'' +
               ", subscribedAt=" + subscribedAt +
               '}';
    }

    /**
     * Produces a shortened token representation safe for logs and debug output.
     *
     * @param token raw registration token (may be null)
     * @return masked token representation
     */
    public static String maskToken(String token) {
        if (token == null) {
            return "null";
        }
        if (token.length() <= 12) {
            return "***";
        }
        return token.substring(0, 8) + "..." + token.substring(token.length() - 4);
    }
}
