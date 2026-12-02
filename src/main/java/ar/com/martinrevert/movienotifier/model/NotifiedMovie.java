package ar.com.martinrevert.movienotifier.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Entity
@Table(
    name = "notified_movies",
    indexes = {
        @Index(name = "idx_notified_movies_notified_at", columnList = "notified_at")
    }
)
public class NotifiedMovie implements Persistable<Integer> {

    @Id
    private Integer movieId;

    @Column(nullable = false)
    private String title;

    @Column(name = "notified_at", nullable = false)
    private LocalDateTime notifiedAt;

    @Column(name = "notified")
    private Boolean notified;

    @Transient
    private boolean isNew = true;

    /**
     * Creates an empty notified movie record with current UTC timestamp.
     */
    public NotifiedMovie() {
        this.notifiedAt = LocalDateTime.now(ZoneOffset.UTC);
        this.notified = Boolean.TRUE;
    }

    /**
     * Creates a notified movie record with id, title, and current UTC timestamp.
     *
     * @param movieId movie identifier
     * @param title movie title
     */
    public NotifiedMovie(Integer movieId, String title) {
        this(movieId, title, LocalDateTime.now(ZoneOffset.UTC), true);
    }

    /**
     * Creates a notified movie record with explicit timestamp and notification outcome.
     *
     * @param movieId movie identifier
     * @param title movie title
     * @param notifiedAt evaluation/notification timestamp (UTC)
     * @param notified true when a push notification was dispatched, false when skipped by filters
     */
    public NotifiedMovie(Integer movieId, String title, LocalDateTime notifiedAt, boolean notified) {
        this.movieId = movieId;
        this.title = title;
        this.notifiedAt = notifiedAt;
        this.notified = notified;
    }

    @Override
    public Integer getId() {
        return movieId;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    /**
     * Gets movie identifier.
     *
     * @return movie id
     */
    public Integer getMovieId() {
        return movieId;
    }

    /**
     * Sets movie identifier.
     *
     * @param movieId movie id
     */
    public void setMovieId(Integer movieId) {
        this.movieId = movieId;
    }

    /**
     * Gets movie title.
     *
     * @return movie title
     */
    public String getTitle() {
        return title;
    }

    /**
     * Sets movie title.
     *
     * @param title movie title
     */
    public void setTitle(String title) {
        this.title = title;
    }

    /**
     * Gets notification timestamp.
     *
     * @return notification time
     */
    public LocalDateTime getNotifiedAt() {
        return notifiedAt;
    }

    /**
     * Sets notification timestamp.
     *
     * @param notifiedAt notification time
     */
    public void setNotifiedAt(LocalDateTime notifiedAt) {
        this.notifiedAt = notifiedAt;
    }

    /**
     * Indicates whether a push notification was dispatched for this movie.
     * Legacy rows where this column is {@code null} are treated as notified.
     *
     * @return {@code true} if notified (or legacy {@code null}), {@code false} if skipped by filters
     */
    public boolean isNotified() {
        return notified == null || notified;
    }

    /**
     * Sets whether a push notification was dispatched for this movie.
     *
     * @param notified notification outcome flag
     */
    public void setNotified(Boolean notified) {
        this.notified = notified;
    }
}
