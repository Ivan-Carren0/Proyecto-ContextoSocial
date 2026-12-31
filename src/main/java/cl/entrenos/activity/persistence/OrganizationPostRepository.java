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
            JOIN FETCH activity.creator creator
            LEFT JOIN FETCH creator.personProfile
            WHERE organization.verificationState = :verificationState
            AND creator.status = :accountStatus
            AND creator.adminApproved = true
            AND activity.status = :activityStatus
            AND activity.startsAt > :minimumStart
            ORDER BY post.publishedAt DESC, post.id ASC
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

    List<OrganizationPost>
    findByOrganization_AccountIdOrderByPublishedAtDesc(
            UUID organizationId
    );

    Optional<OrganizationPost> findByIdAndOrganization_AccountId(
            UUID id,
            UUID organizationId
    );

    List<OrganizationPost> findByActivity_Id(UUID activityId);

    @Query("""
            SELECT post.activity.id
            FROM OrganizationPost post
            WHERE post.id = :postId
            AND post.organization.accountId = :organizationId
            """)
    Optional<UUID> findOwnedActivityId(
            @Param("postId") UUID postId,
            @Param("organizationId") UUID organizationId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT post
            FROM OrganizationPost post
            WHERE post.id = :id
            AND post.organization.accountId = :organizationId
            """)
    Optional<OrganizationPost> findOwnedPostForUpdate(
            @Param("id") UUID id,
            @Param("organizationId") UUID organizationId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT post
            FROM OrganizationPost post
            WHERE post.activity.id = :activityId
            ORDER BY post.id ASC
            """)
    List<OrganizationPost> findByActivityIdForUpdate(
            @Param("activityId") UUID activityId
    );
}