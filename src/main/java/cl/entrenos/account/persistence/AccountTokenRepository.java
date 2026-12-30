package cl.entrenos.account.persistence;

import cl.entrenos.account.domain.AccountToken;
import cl.entrenos.account.domain.TokenPurpose;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

public interface AccountTokenRepository extends JpaRepository<AccountToken, UUID> {

    Optional<AccountToken> findByTokenHashAndPurpose(String tokenHash, TokenPurpose purpose);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from AccountToken t where t.tokenHash = :tokenHash and t.purpose = :purpose")
    Optional<AccountToken> findByTokenHashAndPurposeForUpdate(
            @Param("tokenHash") String tokenHash, @Param("purpose") TokenPurpose purpose);

    Optional<AccountToken> findTopByAccount_IdAndPurposeOrderByCreatedAtDesc(
            java.util.UUID accountId, TokenPurpose purpose);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from AccountToken t where t.account.id = :accountId "
            + "and t.purpose = :purpose and t.usedAt is null")
    List<AccountToken> findUnusedByAccountIdAndPurposeForUpdate(
            @Param("accountId") UUID accountId, @Param("purpose") TokenPurpose purpose);

    @Query("select t.account.id from AccountToken t where t.tokenHash = :tokenHash and t.purpose = :purpose")
    Optional<UUID> findAccountIdByTokenHashAndPurpose(
            @Param("tokenHash") String tokenHash, @Param("purpose") TokenPurpose purpose);
}
