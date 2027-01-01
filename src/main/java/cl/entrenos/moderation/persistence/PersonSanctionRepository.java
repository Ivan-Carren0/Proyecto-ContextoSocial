package cl.entrenos.moderation.persistence;

import cl.entrenos.moderation.domain.PersonSanction;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PersonSanctionRepository extends JpaRepository<PersonSanction, UUID> {

    boolean existsByAccount_IdAndActiveTrue(UUID accountId);

    Optional<PersonSanction> findFirstByAccount_IdAndActiveTrueOrderByIssuedAtDesc(UUID accountId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select sanction from PersonSanction sanction where sanction.id = :id")
    Optional<PersonSanction> findByIdForUpdate(@Param("id") UUID id);
}
