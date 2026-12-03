package ar.com.martinrevert.movienotifier.repository;

import ar.com.martinrevert.movienotifier.model.MulticastDelivery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface MulticastDeliveryRepository extends JpaRepository<MulticastDelivery, Long> {

    /**
     * Returns the most recently persisted FCM multicast delivery summary.
     *
     * @return latest delivery, if any
     */
    Optional<MulticastDelivery> findTopByOrderBySentAtDescIdDesc();
}
