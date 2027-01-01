package cl.entrenos.activity.persistence;

import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActivityRepository extends JpaRepository<Activity, UUID> {

    Optional<Activity> findByIdAndStatus(UUID id, ActivityStatus status);

    List<Activity> findByCreator_IdAndStatus(UUID creatorId, ActivityStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select activity from Activity activity where activity.creator.id = :creatorId "
            + "and activity.status = :status order by activity.id")
    List<Activity> findByCreator_IdAndStatusForUpdate(
            @Param("creatorId") UUID creatorId,
            @Param("status") ActivityStatus status);

    List<Activity> findByCreator_IdOrderByStartsAtAsc(UUID creatorId);

    Optional<Activity> findByIdAndCreator_Id(UUID activityId, UUID creatorId);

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

    @Query(value = """
            SELECT CAST(a.id AS VARCHAR(36)) AS "activityId",
                   CASE ac.account_type
                       WHEN 'PERSON' THEN pp.display_name
                       WHEN 'ORGANIZATION' THEN op.legal_name
                       ELSE NULL
                   END AS "organizerName"
            FROM activity a
            JOIN account ac ON ac.id = a.creator_account_id
            LEFT JOIN person_profile pp ON pp.account_id = ac.id
            LEFT JOIN organization_profile op ON op.account_id = ac.id
            WHERE a.id IN (:activityIds)
            """, nativeQuery = true)
    List<ActivityOrganizerProjection> findPublicOrganizerNames(@Param("activityIds") Collection<UUID> activityIds);

    @Query(value = """
            SELECT a.*
            FROM activity a
            WHERE a.status = 'PUBLISHED'
              AND (:searchPattern IS NULL
                   OR lower(a.title) LIKE :searchPattern ESCAPE '!'
                   OR lower(a.category) LIKE :searchPattern ESCAPE '!'
                   OR lower(coalesce(a.description, '')) LIKE :searchPattern ESCAPE '!'
                   OR lower(a.location_text) LIKE :searchPattern ESCAPE '!'
                   OR lower(coalesce(a.commune, '')) LIKE :searchPattern ESCAPE '!')
              AND (:category IS NULL OR a.category = :category)
              AND (:commune IS NULL OR a.commune = :commune)
              AND (CAST(:startsFrom AS timestamp with time zone) IS NULL
                   OR a.starts_at >= CAST(:startsFrom AS timestamp with time zone))
              AND (CAST(:startsBefore AS timestamp with time zone) IS NULL
                   OR a.starts_at < CAST(:startsBefore AS timestamp with time zone))
              AND (:nearKm IS NULL OR :viewerLatitude IS NULL OR :viewerLongitude IS NULL
                   OR (a.location_latitude IS NOT NULL AND a.location_longitude IS NOT NULL
                       AND 6371.0088 * 2 * ASIN(SQRT(
                           POWER(SIN(RADIANS(:viewerLatitude - a.location_latitude) / 2), 2)
                           + COS(RADIANS(:viewerLatitude)) * COS(RADIANS(a.location_latitude))
                           * POWER(SIN(RADIANS(:viewerLongitude - a.location_longitude) / 2), 2)
                       )) <= :nearKm))
            ORDER BY a.starts_at ASC, a.id ASC
            """,
            countQuery = """
            SELECT COUNT(*)
            FROM activity a
            WHERE a.status = 'PUBLISHED'
              AND (:searchPattern IS NULL
                   OR lower(a.title) LIKE :searchPattern ESCAPE '!'
                   OR lower(a.category) LIKE :searchPattern ESCAPE '!'
                   OR lower(coalesce(a.description, '')) LIKE :searchPattern ESCAPE '!'
                   OR lower(a.location_text) LIKE :searchPattern ESCAPE '!'
                   OR lower(coalesce(a.commune, '')) LIKE :searchPattern ESCAPE '!')
              AND (:category IS NULL OR a.category = :category)
              AND (:commune IS NULL OR a.commune = :commune)
              AND (CAST(:startsFrom AS timestamp with time zone) IS NULL
                   OR a.starts_at >= CAST(:startsFrom AS timestamp with time zone))
              AND (CAST(:startsBefore AS timestamp with time zone) IS NULL
                   OR a.starts_at < CAST(:startsBefore AS timestamp with time zone))
              AND (:nearKm IS NULL OR :viewerLatitude IS NULL OR :viewerLongitude IS NULL
                   OR (a.location_latitude IS NOT NULL AND a.location_longitude IS NOT NULL
                       AND 6371.0088 * 2 * ASIN(SQRT(
                           POWER(SIN(RADIANS(:viewerLatitude - a.location_latitude) / 2), 2)
                           + COS(RADIANS(:viewerLatitude)) * COS(RADIANS(a.location_latitude))
                           * POWER(SIN(RADIANS(:viewerLongitude - a.location_longitude) / 2), 2)
                       )) <= :nearKm))
            """,
            nativeQuery = true)
    Page<Activity> searchPublished(
            @Param("searchPattern") String searchPattern,
            @Param("category") String category,
            @Param("commune") String commune,
            @Param("startsFrom") OffsetDateTime startsFrom,
            @Param("startsBefore") OffsetDateTime startsBefore,
            @Param("nearKm") BigDecimal nearKm,
            @Param("viewerLatitude") BigDecimal viewerLatitude,
            @Param("viewerLongitude") BigDecimal viewerLongitude,
            Pageable pageable);
}
