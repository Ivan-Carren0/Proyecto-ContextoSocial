package cl.entrenos.emergency.persistence;

import cl.entrenos.emergency.domain.EmergencyAlert;
import cl.entrenos.emergency.domain.EmergencyAlertStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EmergencyAlertRepository extends JpaRepository<EmergencyAlert, UUID> {
    Optional<EmergencyAlert> findByOwner_IdAndIdempotencyKey(UUID ownerId, String key);

    long countByOwner_Id(UUID ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select alert from EmergencyAlert alert where alert.id = :id")
    Optional<EmergencyAlert> findByIdForUpdate(@Param("id") UUID id);

    @Query("""
            select alert.id from EmergencyAlert alert
            where alert.state in :states and alert.escalationReadyAt <= :now
            order by alert.escalationReadyAt, alert.id
            """)
    List<UUID> findDueForEscalation(@Param("states") List<EmergencyAlertStatus> states,
                                    @Param("now") OffsetDateTime now, Pageable pageable);
}
