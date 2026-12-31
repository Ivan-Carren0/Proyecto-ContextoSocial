package cl.entrenos.activity.persistence;

import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.OrganizationPost;
import cl.entrenos.activity.domain.OrganizationVerificationState;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrganizationPostRepository
        extends JpaRepository<OrganizationPost, UUID> {

    @Query("""
            SELECT post
            FROM OrganizationPost post
            JOIN FETCH post.organization organization
            JOIN FETCH post.activity activity
            JOIN activity.creator creator
            WHERE organization.verificationState = :verificationState
            AND creator.status = :accountStatus
            AND creator.adminApproved = true
            AND activity.status = :activityStatus
            AND activity.startsAt > :minimumStart
            ORDER BY post.publishedAt DESC
            """)
    List<OrganizationPost> findVisiblePosts(
            @Param("verificationState")
            OrganizationVerificationState verificationState,

            @Param("accountStatus")
            AccountStatus accountStatus,

            @Param("activityStatus")
            ActivityStatus activityStatus,

            @Param("minimumStart")
            OffsetDateTime minimumStart
    );

    List<OrganizationPost> findByOrganization_AccountIdOrderByPublishedAtDesc(UUID organizationId);

    List<OrganizationPost> findByActivity_Id(UUID activityId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT post
            FROM OrganizationPost post
            WHERE post.id = :id
            """)
    Optional<OrganizationPost> findByIdForUpdate(@Param("id") UUID id);
}