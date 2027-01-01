package cl.entrenos.trust.persistence;

import cl.entrenos.trust.domain.TrustInvitation;
import cl.entrenos.trust.domain.TrustInvitationState;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TrustInvitationRepository
        extends JpaRepository<TrustInvitation, UUID> {

    Optional<TrustInvitation> findByTokenHash(String tokenHash);

    List<TrustInvitation> findAllByOwner_IdOrderByCreatedAtDesc(
            UUID ownerId);

    List<TrustInvitation> findAllByOwner_IdAndInvitedEmailAndState(
            UUID ownerId,
            String invitedEmail,
            TrustInvitationState state);

    @Query("""
            SELECT invitation.owner.id
            FROM TrustInvitation invitation
            WHERE invitation.id = :invitationId
            """)
    Optional<UUID> findOwnerIdByInvitationId(
            @Param("invitationId") UUID invitationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT invitation
            FROM TrustInvitation invitation
            WHERE invitation.id = :invitationId
            """)
    Optional<TrustInvitation> findByIdForUpdate(
            @Param("invitationId") UUID invitationId);
}