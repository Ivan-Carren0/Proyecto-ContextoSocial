package cl.entrenos.account.persistence;

import cl.entrenos.account.domain.NotificationPreference;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface NotificationPreferenceRepository
        extends JpaRepository<NotificationPreference, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT preference
            FROM NotificationPreference preference
            WHERE preference.personId = :personId
            """)
    Optional<NotificationPreference> findByPersonIdForUpdate(
            @Param("personId") UUID personId
    );

    @Query("""
            SELECT preference.eventReminderEnabled
            FROM NotificationPreference preference
            WHERE preference.personId = :personId
            """)
    Optional<Boolean> findEventReminderEnabledByPersonId(
            @Param("personId") UUID personId
    );

    @Query("""
            SELECT preference.nearbyEnabled
            FROM NotificationPreference preference
            WHERE preference.personId = :personId
            """)
    Optional<Boolean> findNearbyEnabledByPersonId(
            @Param("personId") UUID personId
    );
}