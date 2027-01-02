package cl.entrenos.emergency.persistence;

import cl.entrenos.emergency.domain.EmergencyAlertDelivery;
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

public interface EmergencyAlertDeliveryRepository extends JpaRepository<EmergencyAlertDelivery, UUID> {
    Optional<EmergencyAlertDelivery> findByAlert_IdAndRecipient_Id(UUID alertId, UUID recipientId);

    List<EmergencyAlertDelivery> findAllByAlert_IdOrderByIdAsc(UUID alertId);

    List<EmergencyAlertDelivery> findAllByRelationship_Id(UUID relationshipId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select delivery from EmergencyAlertDelivery delivery where delivery.id = :id")
    Optional<EmergencyAlertDelivery> findByIdForUpdate(@Param("id") UUID id);

    @Query("select delivery.relationship.id from EmergencyAlertDelivery delivery where delivery.id = :id")
    Optional<UUID> findRelationshipId(@Param("id") UUID id);

    @Query("select delivery.alert.id from EmergencyAlertDelivery delivery where delivery.id = :id")
    Optional<UUID> findAlertId(@Param("id") UUID id);

    @Query("""
            select delivery.id from EmergencyAlertDelivery delivery
            where (delivery.status = cl.entrenos.emergency.domain.EmergencyAlertDeliveryStatus.PENDING
                   and delivery.availableAt <= :now)
               or (delivery.status = cl.entrenos.emergency.domain.EmergencyAlertDeliveryStatus.SENDING
                   and delivery.leaseUntil <= :now)
            order by delivery.availableAt, delivery.id
            """)
    List<UUID> findDueIds(@Param("now") OffsetDateTime now, Pageable pageable);

    @Query("""
            select delivery.id from EmergencyAlertDelivery delivery
            where delivery.alert.id = :alertId
              and delivery.status = cl.entrenos.emergency.domain.EmergencyAlertDeliveryStatus.PENDING
              and delivery.attemptCount = 0
              and delivery.availableAt <= :now
            order by delivery.id
            """)
    List<UUID> findInitialDueIdsForAlert(@Param("alertId") UUID alertId,
                                         @Param("now") OffsetDateTime now, Pageable pageable);

    @Query("""
            select delivery.id from EmergencyAlertDelivery delivery
            where delivery.alert.id = :alertId
              and delivery.id > :afterId
              and delivery.status = cl.entrenos.emergency.domain.EmergencyAlertDeliveryStatus.PENDING
              and delivery.attemptCount = 0
              and delivery.availableAt <= :now
            order by delivery.id
            """)
    List<UUID> findInitialDueIdsForAlertAfter(@Param("alertId") UUID alertId,
                                              @Param("now") OffsetDateTime now,
                                              @Param("afterId") UUID afterId,
                                              Pageable pageable);
}
