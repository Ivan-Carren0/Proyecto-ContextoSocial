package cl.entrenos.trust.persistence;

import cl.entrenos.trust.domain.AccountBlock;
import cl.entrenos.trust.service.TrustedPersonSummary;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Canonical account-block reads reused by trusted views and RF-23. */
public interface AccountBlockRepository extends JpaRepository<AccountBlock, UUID> {

    boolean existsByBlocker_IdAndBlocked_IdAndActiveTrue(
            UUID blockerId,
            UUID blockedId);

    @Query("""
            select new cl.entrenos.trust.service.TrustedPersonSummary(blocked.id, profile.displayName)
            from AccountBlock accountBlock
            join accountBlock.blocked blocked
            join blocked.personProfile profile
            where accountBlock.blocker.id = :ownerId and accountBlock.active = true
            """)
    List<TrustedPersonSummary> findActiveBlockedUsers(@Param("ownerId") UUID ownerId);
}
