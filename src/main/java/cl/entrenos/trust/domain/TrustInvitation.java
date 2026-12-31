package cl.entrenos.trust.domain;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.service.EmailAddressNormalizer;
import jakarta.persistence.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "trust_invitation")
public class TrustInvitation {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_account_id", nullable = false)
    private Account owner;

    @Column(name = "invited_email", nullable = false, length = 254)
    private String invitedEmail;

    @Column(name = "invited_name", nullable = false, length = 100)
    private String invitedName;

    @Column(name = "relationship_label", nullable = false, length = 100)
    private String relationshipLabel;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TrustInvitationState state;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "resolved_at")
    private OffsetDateTime resolvedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected TrustInvitation() {
    }

    public TrustInvitation(
            Account owner,
            String invitedEmail,
            String invitedName,
            String relationshipLabel,
            String tokenHash,
            OffsetDateTime createdAt) {

        if (!isEligiblePerson(owner)) {
            throw new IllegalArgumentException(
                    "La cuenta titular debe ser una persona activa.");
        }

        String normalizedEmail =
                EmailAddressNormalizer.normalize(invitedEmail);

        if (normalizedEmail.isBlank()
                || normalizedEmail.length() > 254
                || normalizedEmail.equals(owner.getEmailNormalized())) {

            throw new IllegalArgumentException(
                    "El correo de invitación no es válido.");
        }

        validateTokenHash(tokenHash);

        this.id = UUID.randomUUID();
        this.owner = owner;
        this.invitedEmail = normalizedEmail;
        this.invitedName = required(invitedName, 100);
        this.relationshipLabel = required(relationshipLabel, 100);
        this.tokenHash = tokenHash;
        this.state = TrustInvitationState.PENDING;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.expiresAt = createdAt.plusDays(7);
    }

    public void reissueToken(
            String newTokenHash,
            String invitedName,
            String relationshipLabel,
            OffsetDateTime now) {

        if (!isPendingAt(now)) {
            throw new IllegalStateException(
                    "La invitación ya no está pendiente.");
        }

        validateTokenHash(newTokenHash);

        this.invitedName = required(invitedName, 100);
        this.relationshipLabel = required(relationshipLabel, 100);
        this.tokenHash = newTokenHash;
    }

    public boolean isPendingAt(OffsetDateTime now) {

        return now != null
                && state == TrustInvitationState.PENDING
                && !now.isBefore(createdAt)
                && now.isBefore(expiresAt);
    }

    public TrustInvitationState effectiveStateAt(
            OffsetDateTime now) {

        Objects.requireNonNull(now);

        if (state == TrustInvitationState.PENDING
                && !now.isBefore(expiresAt)) {

            return TrustInvitationState.EXPIRED;
        }

        return state;
    }

    public boolean expireIfDue(OffsetDateTime now) {

        if (effectiveStateAt(now) != TrustInvitationState.EXPIRED
                || state != TrustInvitationState.PENDING) {

            return false;
        }

        state = TrustInvitationState.EXPIRED;
        resolvedAt = expiresAt;

        return true;
    }

    public void accept(Account requester, OffsetDateTime now) {

        requirePendingRecipient(requester, now);

        state = TrustInvitationState.ACCEPTED;
        resolvedAt = now;
    }

    public void decline(Account requester, OffsetDateTime now) {

        requirePendingRecipient(requester, now);

        state = TrustInvitationState.DECLINED;
        resolvedAt = now;
    }

    public boolean matchesTokenHash(String candidateHash) {

        return candidateHash != null
                && MessageDigest.isEqual(
                tokenHash.getBytes(StandardCharsets.US_ASCII),
                candidateHash.getBytes(StandardCharsets.US_ASCII));
    }

    private void requirePendingRecipient(
            Account requester,
            OffsetDateTime now) {

        if (!isEligiblePerson(owner)
                || !isEligiblePerson(requester)
                || requester.getId().equals(owner.getId())
                || !requester.getEmailNormalized().equals(invitedEmail)
                || !isPendingAt(now)) {

            throw new IllegalStateException(
                    "La invitación no está disponible para esta cuenta.");
        }
    }

    private static void validateTokenHash(String tokenHash) {

        if (tokenHash == null
                || !tokenHash.matches("[0-9a-f]{64}")) {

            throw new IllegalArgumentException(
                    "El hash de invitación no es válido.");
        }
    }

    private static boolean isEligiblePerson(Account account) {

        return account != null
                && account.getAccountType() == AccountType.PERSON
                && account.isEligibleForAccess();
    }

    private static String required(String value, int maxLength) {

        if (value == null
                || value.isBlank()
                || value.strip().length() > maxLength) {

            throw new IllegalArgumentException(
                    "Los datos de invitación no son válidos.");
        }

        return value.strip();
    }

    public UUID getId() {
        return id;
    }

    public Account getOwner() {
        return owner;
    }

    public String getInvitedEmail() {
        return invitedEmail;
    }

    public String getInvitedName() {
        return invitedName;
    }

    public String getRelationshipLabel() {
        return relationshipLabel;
    }

    public TrustInvitationState getState() {
        return state;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public OffsetDateTime getResolvedAt() {
        return resolvedAt;
    }
}