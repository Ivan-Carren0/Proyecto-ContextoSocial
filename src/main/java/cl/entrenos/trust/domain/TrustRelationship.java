package cl.entrenos.trust.domain;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(
        name = "trust_relationship",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_trust_relationship_accounts",
                columnNames = {
                        "owner_account_id",
                        "trusted_account_id"
                }))
public class TrustRelationship {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_account_id", nullable = false)
    private Account owner;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "trusted_account_id", nullable = false)
    private Account trustedPerson;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "invitation_id",
            nullable = false,
            unique = true)
    private TrustInvitation invitation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TrustRelationshipState state;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(
            name = "trust_permission",
            joinColumns = @JoinColumn(name = "relationship_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 40)
    private Set<TrustPermissionCategory> permissions =
            new LinkedHashSet<>();

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected TrustRelationship() {
    }

    public TrustRelationship(
            TrustInvitation invitation,
            Account trustedPerson,
            OffsetDateTime now) {

        requireAcceptedInvitation(
                invitation, trustedPerson, now);

        this.id = UUID.randomUUID();
        this.owner = invitation.getOwner();
        this.trustedPerson = trustedPerson;
        this.invitation = invitation;
        this.state = TrustRelationshipState.ACTIVE;
        this.createdAt = Objects.requireNonNull(now);
        this.updatedAt = now;
    }

    public void replacePermissions(
            Set<TrustPermissionCategory> permissions,
            OffsetDateTime now) {

        Objects.requireNonNull(now);

        if (state != TrustRelationshipState.ACTIVE) {

            throw new IllegalStateException(
                    "El vínculo de confianza no está activo.");
        }

        Set<TrustPermissionCategory> validated =
                Set.copyOf(Objects.requireNonNull(permissions));

        this.permissions.clear();
        this.permissions.addAll(validated);
        this.updatedAt = now;
    }

    public boolean revoke(OffsetDateTime now) {

        Objects.requireNonNull(now);

        if (state == TrustRelationshipState.REVOKED) {
            return false;
        }

        state = TrustRelationshipState.REVOKED;
        permissions.clear();
        revokedAt = now;
        updatedAt = now;

        return true;
    }

    public void activateAgain(
            TrustInvitation newInvitation,
            OffsetDateTime now) {

        if (state != TrustRelationshipState.REVOKED) {

            throw new IllegalStateException(
                    "El vínculo ya está activo.");
        }

        requireAcceptedInvitation(
                newInvitation, trustedPerson, now);

        if (!owner.getId().equals(
                newInvitation.getOwner().getId())
                || invitation.getId().equals(
                newInvitation.getId())) {

            throw new IllegalArgumentException(
                    "Se necesita una nueva invitación aceptada.");
        }

        invitation = newInvitation;
        state = TrustRelationshipState.ACTIVE;
        permissions.clear();
        revokedAt = null;
        updatedAt = now;
    }

    public boolean hasPermission(
            TrustPermissionCategory category) {

        return state == TrustRelationshipState.ACTIVE
                && category != null
                && permissions.contains(category);
    }

    private static void requireAcceptedInvitation(
            TrustInvitation invitation,
            Account trustedPerson,
            OffsetDateTime now) {

        Objects.requireNonNull(now);

        if (invitation == null
                || trustedPerson == null
                || invitation.getState() != TrustInvitationState.ACCEPTED
                || invitation.getResolvedAt() == null
                || now.isBefore(invitation.getResolvedAt())
                || trustedPerson.getAccountType() != AccountType.PERSON
                || !trustedPerson.isEligibleForAccess()
                || invitation.getOwner().getAccountType() != AccountType.PERSON
                || !invitation.getOwner().isEligibleForAccess()
                || invitation.getOwner().getId().equals(
                trustedPerson.getId())
                || !invitation.getInvitedEmail().equals(
                trustedPerson.getEmailNormalized())) {

            throw new IllegalArgumentException(
                    "El vínculo requiere una invitación aceptada válida.");
        }
    }

    public UUID getId() {
        return id;
    }

    public Account getOwner() {
        return owner;
    }

    public Account getTrustedPerson() {
        return trustedPerson;
    }

    public TrustInvitation getInvitation() {
        return invitation;
    }

    public TrustRelationshipState getState() {
        return state;
    }

    public Set<TrustPermissionCategory> getPermissions() {
        return Set.copyOf(permissions);
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }
}