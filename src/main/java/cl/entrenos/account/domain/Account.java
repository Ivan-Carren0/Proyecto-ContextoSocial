package cl.entrenos.account.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "account")
public class Account {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 24)
    private AccountType accountType;

    @Column(name = "email_normalized", nullable = false, unique = true, length = 254)
    private String emailNormalized;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private AccountStatus status;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Column(name = "admin_approved", nullable = false)
    private boolean adminApproved;

    @Column(name = "moderation_blocked", nullable = false)
    private boolean moderationBlocked;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Version
    @Column(nullable = false)
    private long version;

    @OneToOne(mappedBy = "account", cascade = CascadeType.ALL, orphanRemoval = true)
    private PersonProfile personProfile;

    protected Account() {
    }

    private Account(UUID id, AccountType accountType, String emailNormalized,
                    String passwordHash, AccountStatus status,
                    boolean emailVerified, boolean adminApproved,
                    OffsetDateTime createdAt) {

        this.id = id;
        this.accountType = accountType;
        this.emailNormalized = emailNormalized;
        this.passwordHash = passwordHash;
        this.status = status;
        this.emailVerified = emailVerified;
        this.adminApproved = adminApproved;
        this.createdAt = createdAt;
    }

    public static Account pendingPerson(String normalizedEmail, String passwordHash,
                                        OffsetDateTime now) {

        return new Account(UUID.randomUUID(), AccountType.PERSON,
                normalizedEmail, passwordHash, AccountStatus.PENDING_REVIEW,
                false, false, now);
    }

    public static Account pendingOrganization(String normalizedEmail,
                                              String passwordHash,
                                              OffsetDateTime now) {

        return new Account(UUID.randomUUID(), AccountType.ORGANIZATION,
                normalizedEmail, passwordHash, AccountStatus.PENDING_REVIEW,
                false, false, now);
    }

    public static Account initialAdmin(String normalizedEmail, String passwordHash,
                                       OffsetDateTime now) {

        return new Account(UUID.randomUUID(), AccountType.ADMIN,
                normalizedEmail, passwordHash, AccountStatus.ACTIVE,
                true, true, now);
    }

    public void attachPersonProfile(PersonProfile profile) {
        this.personProfile = profile;
        profile.attachTo(this);
    }

    public void markEmailVerified(OffsetDateTime now) {

        if (status != AccountStatus.PENDING_REVIEW) {
            throw new IllegalStateException(
                    "Solo una cuenta pendiente puede verificar su correo."
            );
        }

        emailVerified = true;
        activateIfEligible(now);
    }

    public void applyAdminDecision(ReviewDecision decision, OffsetDateTime now) {

        if (accountType != AccountType.PERSON
                || status != AccountStatus.PENDING_REVIEW) {

            throw new IllegalStateException(
                    "La cuenta no está pendiente de revisión personal."
            );
        }

        if (adminApproved) {
            throw new IllegalStateException(
                    "La cuenta ya fue aprobada por administración."
            );
        }

        if (decision == ReviewDecision.REJECT) {
            adminApproved = false;
            status = AccountStatus.REJECTED;
            return;
        }

        adminApproved = true;
        activateIfEligible(now);
    }

    public void applyOrganizationDecision(ReviewDecision decision) {

        if (accountType != AccountType.ORGANIZATION
                || status != AccountStatus.PENDING_REVIEW
                || adminApproved) {

            throw new IllegalStateException(
                    "La organización no está pendiente de revisión."
            );
        }

        if (decision == null) {
            throw new IllegalArgumentException(
                    "La decisión es obligatoria."
            );
        }

        if (decision == ReviewDecision.APPROVE) {
            adminApproved = true;
            status = AccountStatus.ACTIVE;
        } else {
            adminApproved = false;
            status = AccountStatus.REJECTED;
        }
    }

    public boolean isEligibleForAccess() {

        return status == AccountStatus.ACTIVE
                && adminApproved
                && !moderationBlocked
                && (accountType == AccountType.ORGANIZATION || emailVerified);
    }

    public boolean isModerationBlocked() {
        return moderationBlocked;
    }

    public void blockByModeration() {
        moderationBlocked = true;
    }

    public void unblockByModeration() {
        moderationBlocked = false;
    }

    private void activateIfEligible(OffsetDateTime now) {

        if (status == AccountStatus.PENDING_REVIEW
                && adminApproved
                && emailVerified) {

            status = AccountStatus.ACTIVE;
        }
    }

    public UUID getId() {
        return id;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public String getEmailNormalized() {
        return emailNormalized;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void replacePasswordHash(String passwordHash) {

        if (status != AccountStatus.ACTIVE) {
            throw new IllegalStateException("Solo una cuenta activa puede cambiar su contraseña.");
        }

        if (passwordHash == null || passwordHash.isBlank()) {
            throw new IllegalArgumentException("El hash de contraseña no puede estar vacío.");
        }

        this.passwordHash = passwordHash;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public boolean isAdminApproved() {
        return adminApproved;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public PersonProfile getPersonProfile() {
        return personProfile;
    }
}
