package ar.com.martinrevert.movienotifier.repository;

import ar.com.martinrevert.movienotifier.model.AppSetting;
import ar.com.martinrevert.movienotifier.model.MulticastDelivery;
import ar.com.martinrevert.movienotifier.model.NotifiedMovie;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest(properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.datasource.url=jdbc:h2:mem:dashboard_repo_test;MODE=MariaDB;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
class DashboardRepositoriesDataJpaTest {

    @Autowired
    private AppSettingRepository appSettingRepository;

    @Autowired
    private MulticastDeliveryRepository multicastDeliveryRepository;

    @Autowired
    private NotifiedMovieRepository notifiedMovieRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void persistsAndReadsAppSetting() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 12, 0);
        appSettingRepository.saveAndFlush(new AppSetting("min_rating", "7.1", now));

        AppSetting loaded = appSettingRepository.findById("min_rating").orElseThrow();
        assertEquals("7.1", loaded.getSettingValue());
        assertEquals(now, loaded.getUpdatedAt());
    }

    @Test
    void findsLatestMulticastDeliveryBySentAtDesc() {
        MulticastDelivery older = new MulticastDelivery();
        older.setMovieId(1);
        older.setMovieTitle("Older Movie");
        older.setSentAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        older.setTotalTargets(3);
        older.setSuccessCount(3);
        older.setStatus(MulticastDelivery.STATUS_SUCCESS);

        MulticastDelivery newer = new MulticastDelivery();
        newer.setMovieId(2);
        newer.setMovieTitle("Latest Movie");
        newer.setSentAt(LocalDateTime.of(2026, 12, 2, 11, 30));
        newer.setTotalTargets(5);
        newer.setSuccessCount(4);
        newer.setFailureCount(1);
        newer.setInvalidTokensRemoved(1);
        newer.setBatchCount(1);
        newer.setDurationMs(240L);
        newer.setStatus(MulticastDelivery.STATUS_PARTIAL);

        multicastDeliveryRepository.saveAllAndFlush(List.of(older, newer));

        MulticastDelivery latest = multicastDeliveryRepository.findTopByOrderBySentAtDescIdDesc().orElseThrow();
        assertEquals("Latest Movie", latest.getMovieTitle());
        assertEquals(MulticastDelivery.STATUS_PARTIAL, latest.getStatus());
        assertEquals(4, latest.getSuccessCount());
        assertEquals(1, latest.getInvalidTokensRemoved());
    }

    @Test
    void searchesAndCountsMoviesByStatusAndTitle() {
        notifiedMovieRepository.saveAllAndFlush(List.of(
            new NotifiedMovie(10, "Dune: Part Two", LocalDateTime.of(2026, 12, 1, 12, 0), true, 8.6, "en", "Sci-Fi, Adventure", 2024, "https://img/dune.jpg"),
            new NotifiedMovie(11, "Low Rated Film", LocalDateTime.of(2026, 12, 1, 13, 0), false, 4.9, "en", "Action", 2024, null),
            new NotifiedMovie(12, "Dune Classic", LocalDateTime.of(2026, 12, 2, 9, 0), false, 6.2, "en", "Sci-Fi", 1984, null)
        ));

        assertEquals(1L, notifiedMovieRepository.countNotified());
        assertEquals(2L, notifiedMovieRepository.countSkipped());

        Page<NotifiedMovie> allDune = notifiedMovieRepository.searchMovies(
            "ALL",
            "dune",
            PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "notifiedAt"))
        );
        assertEquals(2, allDune.getTotalElements());
        assertEquals("Dune Classic", allDune.getContent().getFirst().getTitle());

        Page<NotifiedMovie> notifiedOnly = notifiedMovieRepository.searchMovies(
            "NOTIFIED",
            "",
            PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "rating"))
        );
        assertEquals(1, notifiedOnly.getTotalElements());
        assertEquals("Dune: Part Two", notifiedOnly.getContent().getFirst().getTitle());
        assertTrue(notifiedOnly.getContent().getFirst().isNotified());

        // Escaped SQL LIKE wildcards match literally instead of matching all titles
        notifiedMovieRepository.saveAndFlush(
            new NotifiedMovie(13, "100% Pure_Title!", LocalDateTime.of(2026, 12, 2, 10, 0), true, 7.5, "en", "Action", 2025, null)
        );
        Page<NotifiedMovie> wildcardSearch = notifiedMovieRepository.searchMovies(
            "ALL",
            "100!% Pure!_Title!!",
            PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "notifiedAt"))
        );
        assertEquals(1, wildcardSearch.getTotalElements());
        assertEquals(13, wildcardSearch.getContent().getFirst().getMovieId());
    }

    @Test
    void findsNewestMoviesNeedingMetadataOrLegacyStatusBackfillAndPersistsUpdates() {
        NotifiedMovie complete = new NotifiedMovie(100, "Complete", LocalDateTime.of(2026, 12, 2, 12, 0), true, 7.5, "en", "Drama", 2025, null);
        NotifiedMovie missingMeta = new NotifiedMovie(101, "Legacy Missing", LocalDateTime.of(2026, 12, 2, 11, 0), true);
        missingMeta.setNotified(null);
        NotifiedMovie olderMissing = new NotifiedMovie(102, "Older Missing", LocalDateTime.of(2026, 12, 1, 11, 0), false);

        notifiedMovieRepository.saveAllAndFlush(List.of(complete, missingMeta, olderMissing));
        entityManager.clear();

        List<NotifiedMovie> batch = notifiedMovieRepository.findMoviesNeedingBackfill(List.of(-1), PageRequest.of(0, 10));
        assertEquals(2, batch.size());
        assertEquals(101, batch.get(0).getMovieId());
        assertEquals(102, batch.get(1).getMovieId());

        // Detach and update via saveAll (mimicking MovieMetadataBackfillService outside an open session)
        entityManager.clear();
        NotifiedMovie target = batch.get(0);
        target.setRating(5.1);
        target.setLanguage("fr");
        target.setGenres("Drama");
        target.setNotified(false);
        notifiedMovieRepository.saveAllAndFlush(List.of(target));
        entityManager.clear();

        NotifiedMovie reloaded = notifiedMovieRepository.findById(101).orElseThrow();
        assertEquals(5.1, reloaded.getRating());
        assertEquals("fr", reloaded.getLanguage());
        assertEquals("Drama", reloaded.getGenres());
        assertFalse(reloaded.isNotified());

        // Movie 101 is now complete and should no longer appear even without excluding it
        List<NotifiedMovie> remaining = notifiedMovieRepository.findMoviesNeedingBackfill(List.of(-1), PageRequest.of(0, 10));
        assertEquals(1, remaining.size());
        assertEquals(102, remaining.getFirst().getMovieId());
    }

    @Test
    void deletesOnlyMoviesStrictlyOlderThanCutoff() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 11, 2, 12, 0);
        notifiedMovieRepository.saveAllAndFlush(List.of(
            new NotifiedMovie(201, "Expired Movie", cutoff.minusMinutes(1), true, 7.8, "en", "Drama", 2024, null),
            new NotifiedMovie(202, "Exact Cutoff Movie", cutoff, true, 7.4, "en", "Action", 2025, null),
            new NotifiedMovie(203, "Recent Movie", cutoff.plusDays(10), false, 5.5, "en", "Comedy", 2026, null)
        ));

        int deleted = notifiedMovieRepository.deleteOlderThan(cutoff);

        assertEquals(1, deleted);
        assertFalse(notifiedMovieRepository.existsById(201));
        assertTrue(notifiedMovieRepository.existsById(202));
        assertTrue(notifiedMovieRepository.existsById(203));
    }
}
