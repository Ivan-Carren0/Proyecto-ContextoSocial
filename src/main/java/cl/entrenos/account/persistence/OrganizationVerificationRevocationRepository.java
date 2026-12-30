package cl.entrenos.account.persistence;

import cl.entrenos.account.domain.OrganizationVerificationRevocation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface OrganizationVerificationRevocationRepository
        extends JpaRepository<OrganizationVerificationRevocation, UUID> {

    List<OrganizationVerificationRevocation>
    findByOrganizationIdOrderByRevokedAtDesc(UUID organizationId);
}