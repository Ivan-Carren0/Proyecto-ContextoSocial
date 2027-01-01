package cl.entrenos.activity.persistence;

import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActivityEnrollmentRepository extends JpaRepository<ActivityEnrollment, UUID> {

    Optional<ActivityEnrollment> findByPerson_IdAndActivity_Id(UUID personId, UUID activityId);

    @Query("""
            select enrollment
            from ActivityEnrollment enrollment
            join fetch enrollment.activity activity
            where (enrollment.person.id = :firstPersonId or enrollment.person.id = :secondPersonId)
              and enrollment.status = cl.entrenos.activity.domain.ActivityEnrollmentStatus.CONFIRMED
              and activity.status in (
                  cl.entrenos.activity.domain.ActivityStatus.PUBLISHED,
                  cl.entrenos.activity.domain.ActivityStatus.COMPLETED)
            order by activity.id, enrollment.person.id
            """)
    List<ActivityEnrollment> findConfirmedMessagingActivitiesForPeople(
            @Param("firstPersonId") UUID firstPersonId,
            @Param("secondPersonId") UUID secondPersonId);

    long countByActivity_IdAndStatus(UUID activityId, ActivityEnrollmentStatus status);

    @Query("""
            select enrollment
            from ActivityEnrollment enrollment
            join fetch enrollment.activity
            where enrollment.person.id = :personId
            order by enrollment.activity.startsAt asc, enrollment.id asc
            """)
    List<ActivityEnrollment> findAllForPerson(@Param("personId") UUID personId);

    @Query("""
            select enrollment.activity.id as activityId, count(enrollment.id) as occupiedSlots
            from ActivityEnrollment enrollment
            where enrollment.status = :status
              and enrollment.activity.id in :activityIds
            group by enrollment.activity.id
            """)
    List<ActivityEnrollmentCountProjection> countOccupiedByActivityIds(
            @Param("activityIds") Collection<UUID> activityIds,
            @Param("status") ActivityEnrollmentStatus status);

    @Query("""
            select count(enrollment.id)
            from ActivityEnrollment enrollment
            where enrollment.person.id = :personId
              and enrollment.status = cl.entrenos.activity.domain.ActivityEnrollmentStatus.CONFIRMED
              and enrollment.reminderViewedAt is null
              and enrollment.activity.status = cl.entrenos.activity.domain.ActivityStatus.PUBLISHED
              and enrollment.activity.startsAt > :now
              and enrollment.activity.startsAt <= :horizon
            """)
    long countUnreadCurrentReminders(
            @Param("personId") UUID personId,
            @Param("now") OffsetDateTime now,
            @Param("horizon") OffsetDateTime horizon);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE activity_enrollment enrollment
            SET reminder_viewed_at = :now, updated_at = :now
            WHERE enrollment.person_account_id = :personId
              AND enrollment.status = 'CONFIRMED'
              AND enrollment.reminder_viewed_at IS NULL
              AND EXISTS (
                  SELECT 1
                  FROM activity activity
                  WHERE activity.id = enrollment.activity_id
                    AND activity.status = 'PUBLISHED'
                    AND activity.starts_at > :now
                    AND activity.starts_at <= :horizon
              )
            """, nativeQuery = true)
    int markCurrentRemindersViewed(
            @Param("personId") UUID personId,
            @Param("now") OffsetDateTime now,
            @Param("horizon") OffsetDateTime horizon);

    @Query("""
            select enrollment.activity.id as activityId,
                   enrollment.person.id as personId,
                   enrollment.person.emailNormalized as email,
                   enrollment.activity.title as activityTitle
            from ActivityEnrollment enrollment
            where enrollment.status = cl.entrenos.activity.domain.ActivityEnrollmentStatus.CONFIRMED
              and enrollment.activity.id in :activityIds
            order by enrollment.person.id, enrollment.activity.title
            """)
    List<EnrollmentCancellationRecipientProjection> findConfirmedCancellationRecipients(
            @Param("activityIds") Collection<UUID> activityIds);

    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE activity_enrollment
            SET status = 'CANCELLED', updated_at = :now
            WHERE activity_id = :activityId AND status = 'CONFIRMED'
            """, nativeQuery = true)
    int cancelConfirmedForActivity(@Param("activityId") UUID activityId,
                                   @Param("now") OffsetDateTime now);

    @Query("""
            select enrollment.person.id as personId,
                   enrollment.person.personProfile.displayName as displayName,
                   enrollment.person.personProfile.showPhotoInActivity as showPhotoInActivity,
                   enrollment.person.personProfile.showInterestsInActivity as showInterestsInActivity,
                   case when enrollment.person.personProfile.showInterestsInActivity = true
                        then interest else null end as interest,
                   enrollment.status as status
            from ActivityEnrollment enrollment
            left join enrollment.person.personProfile.interests interest
            where enrollment.activity.id = :activityId
            order by enrollment.person.personProfile.displayName asc, enrollment.id asc
            """)
    List<ActivityParticipantProjection> findParticipantsForActivity(@Param("activityId") UUID activityId);

    @Query("""
            select enrollment.person.id as personId,
                   enrollment.person.personProfile.displayName as displayName,
                   enrollment.person.personProfile.showPhotoInActivity as showPhotoInActivity,
                   enrollment.person.personProfile.showInterestsInActivity as showInterestsInActivity,
                   case when enrollment.person.personProfile.showInterestsInActivity = true
                        then interest else null end as interest,
                   enrollment.status as status
            from ActivityEnrollment enrollment
            left join enrollment.person.personProfile.interests interest
            where enrollment.activity.id = :activityId
              and enrollment.status = cl.entrenos.activity.domain.ActivityEnrollmentStatus.CONFIRMED
            order by enrollment.person.personProfile.displayName asc, enrollment.id asc
            """)
    List<ActivityParticipantProjection> findConfirmedParticipantsForActivity(@Param("activityId") UUID activityId);
}
