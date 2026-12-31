package cl.entrenos.activity.persistence;

import cl.entrenos.activity.domain.ActivityEnrollment;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ActivitySupportNeedsRepository
        extends Repository<ActivityEnrollment, UUID> {

    @Query("""
            SELECT enrollment
            FROM ActivityEnrollment enrollment
            JOIN FETCH enrollment.person person
            LEFT JOIN FETCH person.personProfile
            WHERE enrollment.activity.id = :activityId
              AND enrollment.status =
                  cl.entrenos.activity.domain.ActivityEnrollmentStatus.CONFIRMED
              AND enrollment.shareSupportNeeds = true
            ORDER BY enrollment.id
            """)
    List<ActivityEnrollment> findConsentingParticipants(
            @Param("activityId") UUID activityId);
}