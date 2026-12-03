package ar.com.martinrevert.movienotifier.repository;

import ar.com.martinrevert.movienotifier.model.AppSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AppSettingRepository extends JpaRepository<AppSetting, String> {
}
