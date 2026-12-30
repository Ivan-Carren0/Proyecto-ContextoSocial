package cl.entrenos.account.persistence;

import cl.entrenos.account.domain.BootstrapLock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.QueryHints;

import java.util.Optional;

public interface BootstrapLockRepository extends JpaRepository<BootstrapLock, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@jakarta.persistence.QueryHint(name = "jakarta.persistence.lock.timeout", value = "10000"))
    Optional<BootstrapLock> findByLockKey(String lockKey);
}
