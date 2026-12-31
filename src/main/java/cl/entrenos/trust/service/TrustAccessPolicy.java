package cl.entrenos.trust.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.trust.domain.TrustInvitationState;
import cl.entrenos.trust.domain.TrustPermissionCategory;
import cl.entrenos.trust.domain.TrustRelationshipState;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Set;

@Component
public class TrustAccessPolicy {

    private static final int INVITATION_VALIDITY_DAYS = 7;

    public boolean isEligiblePerson(Account account) {

        return account != null
                && account.getAccountType() == AccountType.PERSON
                && account.isEligibleForAccess();
    }

    public OffsetDateTime invitationExpiresAt(
            OffsetDateTime createdAt) {

        return Objects.requireNonNull(createdAt)
                .plusDays(INVITATION_VALIDITY_DAYS);
    }

    public boolean canInvite(Account owner, String invitedEmail) {

        if (!isEligiblePerson(owner)) {
            return false;
        }

        String normalizedEmail =
                EmailAddressNormalizer.normalize(invitedEmail);

        return !normalizedEmail.isBlank()
                && normalizedEmail.length() <= 254
                && !owner.getEmailNormalized()
                .equals(normalizedEmail);
    }

    public TrustInvitationState effectiveInvitationState(
            TrustInvitationState state,
            OffsetDateTime createdAt,
            OffsetDateTime now) {

        Objects.requireNonNull(state);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(now);

        if (state == TrustInvitationState.PENDING
                && !now.isBefore(invitationExpiresAt(createdAt))) {
            return TrustInvitationState.EXPIRED;
        }

        return state;
    }

    public boolean canRespondToInvitation(
            Account owner,
            Account requester,
            String invitedEmail,
            TrustInvitationState state,
            OffsetDateTime createdAt,
            OffsetDateTime now,
            boolean validToken) {

        if (!validToken
                || !isEligiblePerson(owner)
                || !isEligiblePerson(requester)
                || state == null
                || createdAt == null
                || now == null
                || now.isBefore(createdAt)) {
            return false;
        }

        if (owner.getId().equals(requester.getId())) {
            return false;
        }

        String normalizedEmail =
                EmailAddressNormalizer.normalize(invitedEmail);

        if (!requester.getEmailNormalized()
                .equals(normalizedEmail)) {
            return false;
        }

        return effectiveInvitationState(
                state, createdAt, now)
                == TrustInvitationState.PENDING;
    }

    public boolean canManageRelationship(
            Account requester,
            Account owner,
            TrustRelationshipState state) {

        return isEligiblePerson(requester)
                && isEligiblePerson(owner)
                && requester.getId().equals(owner.getId())
                && state == TrustRelationshipState.ACTIVE;
    }

    public boolean canReadCategory(
            Account requester,
            Account owner,
            Account trustedPerson,
            TrustRelationshipState relationshipState,
            Set<TrustPermissionCategory> grantedPermissions,
            TrustPermissionCategory requestedCategory) {

        if (!isEligiblePerson(requester)
                || !isEligiblePerson(owner)
                || !isEligiblePerson(trustedPerson)) {
            return false;
        }

        if (owner.getId().equals(trustedPerson.getId())
                || !requester.getId().equals(
                trustedPerson.getId())) {
            return false;
        }

        if (relationshipState != TrustRelationshipState.ACTIVE
                || grantedPermissions == null
                || requestedCategory == null) {
            return false;
        }

        return grantedPermissions.contains(requestedCategory);
    }
}