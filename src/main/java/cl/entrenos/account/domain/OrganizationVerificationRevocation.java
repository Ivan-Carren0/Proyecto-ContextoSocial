package cl.entrenos.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "organization_verification_revocation")
public class OrganizationVerificationRevocation {

    @Id
    private UUID id;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "admin_id", nullable = false)
    private UUID adminId;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(name = "revoked_at", nullable = false)
    private OffsetDateTime revokedAt;

    protected OrganizationVerificationRevocation() { }

    public OrganizationVerificationRevocation(UUID organizationId, UUID adminId, String reason, OffsetDateTime revokedAt) {
        this.id = UUID.randomUUID();
        this.organizationId = organizationId;
        this.adminId = adminId;
        this.reason = reason;
        this.revokedAt = revokedAt;
    }

    public UUID getId() { return id; }

    public UUID getOrganizationId() { return organizationId; }

    public UUID getAdminId() { return adminId; }

    public String getReason() { return reason; }

    public OffsetDateTime getRevokedAt() { return revokedAt; }
}