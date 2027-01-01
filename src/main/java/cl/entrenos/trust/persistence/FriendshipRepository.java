package cl.entrenos.trust.persistence;

import cl.entrenos.trust.domain.Friendship;
import cl.entrenos.trust.domain.FriendshipState;
import cl.entrenos.trust.service.TrustedPersonSummary;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Canonical friendship queries reused by trusted views and future social workflows. */
public interface FriendshipRepository extends JpaRepository<Friendship, UUID> {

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
