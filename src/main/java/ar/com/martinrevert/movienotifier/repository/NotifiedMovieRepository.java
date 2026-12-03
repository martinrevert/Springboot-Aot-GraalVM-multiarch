package ar.com.martinrevert.movienotifier.repository;

import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Repository
public interface NotifiedMovieRepository extends JpaRepository<NotifiedMovie, Integer> {

    /**
     * Returns all movie IDs from {@code movieIds} that are already persisted.
     *
     * @param movieIds candidate movie identifiers
     * @return list of existing movie IDs
     */
    @Query("select m.movieId from NotifiedMovie m where m.movieId in :movieIds")
    List<Integer> findExistingMovieIds(@Param("movieIds") Collection<Integer> movieIds);

    /**
     * Returns all movies actually notified whose {@code notifiedAt} timestamp is strictly
     * after the given cutoff, ordered from newest to oldest. Legacy rows where
     * {@code notified} is {@code null} are included.
     *
     * @param since earliest (exclusive) timestamp to include
     * @return list of matching notified movie records
     */
    @Query("select m from NotifiedMovie m where m.notifiedAt > :since and (m.notified is null or m.notified = true) order by m.notifiedAt desc")
    List<NotifiedMovie> findRecentlyNotified(@Param("since") LocalDateTime since);

    /**
     * Counts all movies that were notified (including legacy rows where {@code notified} is {@code null}).
     */
    @Query("select count(m) from NotifiedMovie m where m.notified is null or m.notified = true")
    long countNotified();

    /**
     * Counts all movies that were evaluated and skipped by filters.
     */
    @Query("select count(m) from NotifiedMovie m where m.notified = false")
    long countSkipped();

    /**
     * Finds newest persisted movies that are missing metadata (rating/language/genres) or have
     * a legacy {@code null} notification flag, excluding already-attempted IDs.
     */
    @Query("""
        select m from NotifiedMovie m
        where (m.rating is null or m.language is null or m.genres is null or m.notified is null)
          and m.movieId not in :excludedIds
        order by m.notifiedAt desc
        """)
    List<NotifiedMovie> findMoviesNeedingBackfill(
        @Param("excludedIds") Collection<Integer> excludedIds,
        Pageable pageable
    );

    /**
     * Searches movies for the admin table with optional status filter and case-insensitive title search.
     *
     * @param status filter status: {@code ALL}, {@code NOTIFIED}, or {@code SKIPPED}
     * @param search optional title substring (empty or null matches all)
     * @param pageable pagination and sort specification
     * @return page of matching movies
     */
    @Query("""
        select m from NotifiedMovie m
        where (
            :status = 'ALL'
            or (:status = 'NOTIFIED' and (m.notified is null or m.notified = true))
            or (:status = 'SKIPPED' and m.notified = false)
        )
        and (
            :search is null or :search = ''
            or lower(m.title) like lower(concat('%', :search, '%')) escape '!'
        )
        """)
    Page<NotifiedMovie> searchMovies(
        @Param("status") String status,
        @Param("search") String search,
        Pageable pageable
    );

    /**
     * Bulk-deletes persisted movie records whose {@code notifiedAt} timestamp is strictly older
     * than {@code cutoff}. Leverages {@code idx_notified_movies_notified_at}.
     *
     * @param cutoff exclusive upper timestamp bound for deletion
     * @return number of deleted rows
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from NotifiedMovie m where m.notifiedAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") LocalDateTime cutoff);
}
