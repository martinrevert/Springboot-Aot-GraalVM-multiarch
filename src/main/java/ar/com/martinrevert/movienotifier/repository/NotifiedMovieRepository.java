package ar.com.martinrevert.movienotifier.repository;

import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import org.springframework.data.jpa.repository.JpaRepository;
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
}
