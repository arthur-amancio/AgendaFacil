package br.com.agendafacilpro.repo;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import br.com.agendafacilpro.domain.EstablishmentSettings;

public interface EstablishmentSettingsRepo extends JpaRepository<EstablishmentSettings, Long> {

    Optional<EstablishmentSettings> findByEstablishmentId(Long establishmentId);

    @Query(value = "select * from establishment_settings where establishment_id = ?1 for share", nativeQuery = true)
    Optional<EstablishmentSettings> lockForBooking(Long establishmentId);

    boolean existsByEstablishmentId(Long establishmentId);
}
