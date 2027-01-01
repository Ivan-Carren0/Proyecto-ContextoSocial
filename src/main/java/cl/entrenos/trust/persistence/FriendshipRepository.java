package cl.entrenos.trust.persistence;

import cl.entrenos.trust.domain.Friendship;
import cl.entrenos.trust.domain.FriendshipState;
import cl.entrenos.trust.service.TrustedPersonSummary;
import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Canonical friendship queries reused by trusted views and future social workflows. */
public interface FriendshipRepository extends JpaRepository<Friendship, UUID> {

    Optional<Friendship> findByPersonOne_IdAndPersonTwo_Id(
            UUID personOneId,
            UUID personTwoId);

    boolean existsByPersonOne_IdAndPersonTwo_IdAndState(
            UUID personOneId,
            UUID personTwoId,
            FriendshipState state);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select friendship from Friendship friendship where friendship.id = :friendshipId")
    Optional<Friendship> findByIdForUpdate(
            @Param("friendshipId") UUID friendshipId);

    @Query("""
            select friendship.id as friendshipId,
                   friendship.personOne.id as personOneId,
                   friendship.personTwo.id as personTwoId,
                   friendship.state as state,
                   friendship.acceptedAt as acceptedAt
            from Friendship friendship
            where friendship.id = :friendshipId
            """)
    Optional<FriendshipAcceptanceProjection> findAcceptanceById(
            @Param("friendshipId") UUID friendshipId);

    @Query("""
            select friendship
            from Friendship friendship
            join fetch friendship.requestedBy requester
            left join fetch requester.personProfile
            where friendship.state = :state
              and (friendship.personOne.id = :recipientId
                   or friendship.personTwo.id = :recipientId)
              and friendship.requestedBy.id <> :recipientId
            order by friendship.createdAt desc, friendship.id
            """)
    List<Friendship> findIncomingRequests(
            @Param("recipientId") UUID recipientId,
            @Param("state") FriendshipState state);

    @Query("""
            select new cl.entrenos.trust.service.TrustedPersonSummary(personTwo.id, profile.displayName)
            from Friendship friendship
            join friendship.personTwo personTwo
            join personTwo.personProfile profile
            where friendship.personOne.id = :ownerId and friendship.state = :state
            """)
    List<TrustedPersonSummary> findActiveFriendsAsPersonOne(
            @Param("ownerId") UUID ownerId,
            @Param("state") FriendshipState state);

    @Query("""
            select new cl.entrenos.trust.service.TrustedPersonSummary(personOne.id, profile.displayName)
            from Friendship friendship
            join friendship.personOne personOne
            join personOne.personProfile profile
            where friendship.personTwo.id = :ownerId and friendship.state = :state
            """)
    List<TrustedPersonSummary> findActiveFriendsAsPersonTwo(
            @Param("ownerId") UUID ownerId,
            @Param("state") FriendshipState state);
}
