package cl.entrenos.trust.persistence;

import cl.entrenos.trust.domain.TrustRelationship;
import cl.entrenos.trust.domain.TrustRelationshipState;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TrustRelationshipRepository
        extends JpaRepository<TrustRelationship, UUID> {

    Optional<TrustRelationship> findByOwner_IdAndTrustedPerson_Id(
            UUID ownerId,
            UUID trustedPersonId);

    List<TrustRelationship> findAllByOwner_IdOrderByUpdatedAtDesc(
            UUID ownerId);

    List<TrustRelationship> findAllByTrustedPerson_IdAndStateOrderByUpdatedAtDesc(
            UUID trustedPersonId,
            TrustRelationshipState state);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT relationship
            FROM TrustRelationship relationship
            WHERE relationship.id = :relationshipId
            """)
    Optional<TrustRelationship> findByIdForUpdate(
            @Param("relationshipId") UUID relationshipId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT relationship
            FROM TrustRelationship relationship
            WHERE relationship.owner.id = :ownerId
              AND relationship.trustedPerson.id = :trustedPersonId
            """)
    Optional<TrustRelationship> findByAccountsForUpdate(
            @Param("ownerId") UUID ownerId,
            @Param("trustedPersonId") UUID trustedPersonId);
}