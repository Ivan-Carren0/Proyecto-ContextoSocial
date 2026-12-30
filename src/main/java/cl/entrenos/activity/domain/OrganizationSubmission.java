package cl.entrenos.activity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "organization_submission")
public class OrganizationSubmission {

    @Id
    private UUID id;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "submitted_fields", nullable = false, columnDefinition = "TEXT")
    private String submittedFields;

    @Column(name = "submitted_at", nullable = false)
    private OffsetDateTime submittedAt;

    protected OrganizationSubmission() {}

    public OrganizationSubmission(UUID organizationId, String submittedFields, OffsetDateTime submittedAt) {
        this.id = UUID.randomUUID();
        this.organizationId = organizationId;
        this.submittedFields = submittedFields;
        this.submittedAt = submittedAt;
    }

    public UUID getId() { return id; }

    public UUID getOrganizationId() { return organizationId; }

    public String getSubmittedFields() { return submittedFields; }

    public OffsetDateTime getSubmittedAt() { return submittedAt; }
}