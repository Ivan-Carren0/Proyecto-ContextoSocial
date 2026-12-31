package cl.entrenos.activity.persistence;

import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActivityRepository extends JpaRepository<Activity, UUID> {

    List<Activity> findByCreator_IdAndStatus(UUID creatorId, ActivityStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT activity
            FROM Activity activity
            WHERE activity.id = :activityId
            AND activity.creator.id = :creatorId
            """)
    Optional<Activity> findOwnedActivityForUpdate(
            @Param("activityId") UUID activityId,
            @Param("creatorId") UUID creatorId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT activity
        FROM Activity activity
        WHERE activity.id = :activityId
        """)
    Optional<Activity> findByIdForUpdate(
            @Param("activityId") UUID activityId
    );
}