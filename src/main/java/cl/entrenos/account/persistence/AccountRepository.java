package cl.entrenos.account.persistence;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByEmailNormalized(String emailNormalized);

    boolean existsByEmailNormalized(String emailNormalized);

    long countByAccountType(AccountType accountType);

    List<Account> findByAccountTypeAndStatusAndAdminApprovedFalseOrderByCreatedAtAsc(
            AccountType accountType, AccountStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);
}
