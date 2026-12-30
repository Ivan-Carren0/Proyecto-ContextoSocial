package cl.entrenos.activity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "organization_profile")
public class OrganizationProfile {

    @Id
    @Column(name = "account_id")
    private UUID accountId;

    @Column(name = "legal_name", nullable = false, length = 150)
    private String legalName;

    @Column(name = "rut_normalized", nullable = false,
            unique = true, length = 12)
    private String rutNormalized;

    @Column(name = "contact_email", nullable = false, length = 254)
    private String contactEmail;

    @Column(name = "org_type", nullable = false, length = 100)
    private String orgType;

    @Column(name = "responsible_name", nullable = false, length = 150)
    private String responsibleName;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_state", nullable = false, length = 16)
    private OrganizationVerificationState verificationState;

    protected OrganizationProfile() {
    }

    public OrganizationProfile(
            UUID accountId,
            String legalName,
            String rutNormalized,
            String contactEmail,
            String orgType,
            String responsibleName,
            OrganizationVerificationState verificationState) {

        this.accountId = accountId;
        this.legalName = legalName;
        this.rutNormalized = rutNormalized;
        this.contactEmail = contactEmail;
        this.orgType = orgType;
        this.responsibleName = responsibleName;
        this.verificationState = verificationState;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getLegalName() {
        return legalName;
    }

    public String getRutNormalized() {
        return rutNormalized;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public String getOrgType() {
        return orgType;
    }

    public String getResponsibleName() {
        return responsibleName;
    }

    public OrganizationVerificationState getVerificationState() {
        return verificationState;
    }

    public void approveVerification() {

        if (verificationState != OrganizationVerificationState.PENDING) {
            throw new IllegalStateException(
                    "La organización no está pendiente de verificación."
            );
        }

        verificationState = OrganizationVerificationState.VERIFIED;
    }

    public void rejectVerification() {

        if (verificationState != OrganizationVerificationState.PENDING) {
            throw new IllegalStateException(
                    "La organización no está pendiente de verificación."
            );
        }

        verificationState = OrganizationVerificationState.REJECTED;
    }

    public void revokeVerification() {

        if (verificationState != OrganizationVerificationState.VERIFIED) {
            throw new IllegalStateException(
                    "La organización no tiene una verificación vigente."
            );
        }

        verificationState = OrganizationVerificationState.REVOKED;
    }
}