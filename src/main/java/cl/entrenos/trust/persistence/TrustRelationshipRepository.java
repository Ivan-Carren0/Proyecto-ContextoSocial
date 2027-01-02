package cl.entrenos.trust.persistence;

import cl.entrenos.trust.domain.TrustRelationship;
import cl.entrenos.trust.domain.TrustRelationshipState;
import cl.entrenos.trust.domain.TrustPermissionCategory;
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

    @Query("""
            SELECT DISTINCT relationship
            FROM TrustRelationship relationship
            JOIN relationship.permissions permission
            WHERE relationship.owner.id = :ownerId
              AND relationship.state = cl.entrenos.trust.domain.TrustRelationshipState.ACTIVE
              AND permission = :category
            ORDER BY relationship.updatedAt DESC
            """)
    List<TrustRelationship> findAllByOwner_IdAndEmergencyPermission(
            @Param("ownerId") UUID ownerId,
            @Param("category") TrustPermissionCategory category);

    @Query("""
            SELECT COUNT(DISTINCT relationship.id)
            FROM TrustRelationship relationship
            JOIN relationship.permissions permission
            WHERE relationship.owner.id = :ownerId
              AND relationship.state = :state
              AND permission = :category
            """)
    long countByOwner_IdAndStateAndPermission(
            @Param("ownerId") UUID ownerId,
            @Param("state") TrustRelationshipState state,
            @Param("category") TrustPermissionCategory category);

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
