package cl.entrenos.trust.persistence;

import cl.entrenos.trust.domain.AccountBlock;
import cl.entrenos.trust.service.TrustedPersonSummary;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Canonical account-block reads reused by trusted views and RF-23. */
public interface AccountBlockRepository extends JpaRepository<AccountBlock, UUID> {

    boolean existsByBlocker_IdAndBlocked_IdAndActiveTrue(
            UUID blockerId,
            UUID blockedId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select accountBlock from AccountBlock accountBlock "
            + "where accountBlock.blocker.id = :blockerId "
            + "and accountBlock.blocked.id = :blockedId")
    Optional<AccountBlock> findPairForUpdate(
            @Param("blockerId") UUID blockerId,
            @Param("blockedId") UUID blockedId);

    @Query("select accountBlock.blocker.id from AccountBlock accountBlock "
            + "where accountBlock.blocker.id in :blockerIds "
            + "and accountBlock.blocked.id = :blockedId "
            + "and accountBlock.active = true")
    List<UUID> findActiveBlockerIdsAmong(
            @Param("blockerIds") Collection<UUID> blockerIds,
            @Param("blockedId") UUID blockedId);

    List<AccountBlock> findByBlocker_IdOrderByCreatedAtDesc(UUID blockerId);

    @Query("""
            select new cl.entrenos.trust.service.TrustedPersonSummary(blocked.id, profile.displayName)
            from AccountBlock accountBlock
            join accountBlock.blocked blocked
            join blocked.personProfile profile
            where accountBlock.blocker.id = :ownerId and accountBlock.active = true
            """)
    List<TrustedPersonSummary> findActiveBlockedUsers(@Param("ownerId") UUID ownerId);
}
