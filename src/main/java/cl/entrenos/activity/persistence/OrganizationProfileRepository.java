package cl.entrenos.activity.persistence;

import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrganizationProfileRepository
        extends JpaRepository<OrganizationProfile, UUID> {

    boolean existsByAccountIdAndVerificationState(UUID accountId, OrganizationVerificationState verificationState);
    boolean existsByRutNormalized(String rutNormalized);
    List<OrganizationProfile> findByAccountIdIn(Collection<UUID> accountIds);

    List<OrganizationProfile> findByVerificationStateOrderByLegalNameAsc(OrganizationVerificationState verificationState);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select profile
            from OrganizationProfile profile
            where profile.accountId = :accountId
            """)
    Optional<OrganizationProfile> findByAccountIdForUpdate(@Param("accountId") UUID accountId);
}
