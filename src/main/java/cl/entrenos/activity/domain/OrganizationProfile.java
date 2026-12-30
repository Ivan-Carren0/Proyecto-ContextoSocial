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

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_state", nullable = false, length = 16)
    private OrganizationVerificationState verificationState;

    protected OrganizationProfile() {
    }

    public OrganizationProfile(UUID accountId, OrganizationVerificationState verificationState) {
        this.accountId = accountId;
        this.verificationState = verificationState;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public OrganizationVerificationState getVerificationState() {
        return verificationState;
    }
}
