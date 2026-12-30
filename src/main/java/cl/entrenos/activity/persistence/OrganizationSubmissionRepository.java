package cl.entrenos.activity.persistence;

import cl.entrenos.activity.domain.OrganizationSubmission;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface OrganizationSubmissionRepository
        extends JpaRepository<OrganizationSubmission, UUID> { }