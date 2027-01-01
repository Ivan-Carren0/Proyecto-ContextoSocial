package cl.entrenos.trust;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.trust.domain.TrustInvitationState;
import cl.entrenos.trust.domain.TrustPermissionCategory;
import cl.entrenos.trust.domain.TrustRelationshipState;
import cl.entrenos.trust.service.TrustAccessPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TrustAccessPolicyTest {

    private static final OffsetDateTime NOW =
            OffsetDateTime.parse("2026-12-31T12:00:00Z");

    private final TrustAccessPolicy policy =
            new TrustAccessPolicy();

    private Account owner;
    private Account trustedPerson;
    private Account outsider;

    @BeforeEach
    void setUp() {

        owner = activePerson("titular@example.com");

        trustedPerson =
                activePerson("confianza@example.com");

        outsider =
                activePerson("otra@example.com");
    }

    @Test
    void activePersonCanInviteAnotherPerson() {

        assertThat(policy.canInvite(
                owner, "confianza@example.com"))
                .isTrue();
    }

    @Test
    void personCannotInviteTheirOwnEmail() {

        assertThat(policy.canInvite(
                owner, " TITULAR@EXAMPLE.COM "))
                .isFalse();
    }

    @Test
    void organizationCannotCreateTrustInvitation() {

        Account organization = Account.pendingOrganization(
                "organizacion@example.com",
                "password-hash",
                NOW);

        organization.applyOrganizationDecision(
                ReviewDecision.APPROVE);

        assertThat(policy.canInvite(
                organization, "confianza@example.com"))
                .isFalse();
    }

    @Test
    void invitationExpiresAfterSevenDays() {

        assertThat(policy.invitationExpiresAt(NOW))
                .isEqualTo(NOW.plusDays(7));
    }

    @Test
    void invitedPersonCanRespondBeforeExpiration() {

        assertThat(policy.canRespondToInvitation(
                owner,
                trustedPerson,
                "confianza@example.com",
                TrustInvitationState.PENDING,
                NOW,
                NOW.plusDays(6),
                true))
                .isTrue();
    }

    @Test
    void invitationExpiresAtExactDeadline() {

        assertThat(policy.effectiveInvitationState(
                TrustInvitationState.PENDING,
                NOW,
                NOW.plusDays(7)))
                .isEqualTo(TrustInvitationState.EXPIRED);

        assertThat(policy.canRespondToInvitation(
                owner,
                trustedPerson,
                "confianza@example.com",
                TrustInvitationState.PENDING,
                NOW,
                NOW.plusDays(7),
                true))
                .isFalse();
    }

    @Test
    void anotherAccountCannotRespondToInvitation() {

        assertThat(policy.canRespondToInvitation(
                owner,
                outsider,
                "confianza@example.com",
                TrustInvitationState.PENDING,
                NOW,
                NOW.plusHours(1),
                true))
                .isFalse();
    }

    @Test
    void invitationCannotBeAcceptedWithoutValidToken() {

        assertThat(policy.canRespondToInvitation(
                owner,
                trustedPerson,
                "confianza@example.com",
                TrustInvitationState.PENDING,
                NOW,
                NOW.plusHours(1),
                false))
                .isFalse();
    }

    @Test
    void acceptedInvitationCannotBeUsedAgain() {

        assertThat(policy.canRespondToInvitation(
                owner,
                trustedPerson,
                "confianza@example.com",
                TrustInvitationState.ACCEPTED,
                NOW,
                NOW.plusHours(1),
                true))
                .isFalse();
    }

    @Test
    void declinedInvitationCannotBeUsedAgain() {

        assertThat(policy.canRespondToInvitation(
                owner,
                trustedPerson,
                "confianza@example.com",
                TrustInvitationState.DECLINED,
                NOW,
                NOW.plusHours(1),
                true))
                .isFalse();
    }

    @Test
    void onlyOwnerCanManageRelationshipPermissions() {

        assertThat(policy.canManageRelationship(
                owner,
                owner,
                TrustRelationshipState.ACTIVE))
                .isTrue();

        assertThat(policy.canManageRelationship(
                trustedPerson,
                owner,
                TrustRelationshipState.ACTIVE))
                .isFalse();
    }

    @Test
    void trustedPersonCanReadAuthorizedCategory() {

        assertThat(policy.canReadCategory(
                trustedPerson,
                owner,
                trustedPerson,
                TrustRelationshipState.ACTIVE,
                Set.of(
                        TrustPermissionCategory.ACTIVITIES_AND_ENROLLMENTS),
                TrustPermissionCategory.ACTIVITIES_AND_ENROLLMENTS))
                .isTrue();
    }

    @Test
    void trustedPersonCannotReadUnauthorizedCategory() {

        assertThat(policy.canReadCategory(
                trustedPerson,
                owner,
                trustedPerson,
                TrustRelationshipState.ACTIVE,
                Set.of(
                        TrustPermissionCategory.ACTIVITIES_AND_ENROLLMENTS),
                TrustPermissionCategory.BLOCKED_USERS))
                .isFalse();
    }

    @Test
    void revokedRelationshipDoesNotGrantAccess() {

        assertThat(policy.canReadCategory(
                trustedPerson,
                owner,
                trustedPerson,
                TrustRelationshipState.REVOKED,
                Set.of(TrustPermissionCategory.FRIENDSHIPS),
                TrustPermissionCategory.FRIENDSHIPS))
                .isFalse();
    }

    @Test
    void relationshipWithoutPermissionsDoesNotGrantAccess() {

        assertThat(policy.canReadCategory(
                trustedPerson,
                owner,
                trustedPerson,
                TrustRelationshipState.ACTIVE,
                Set.of(),
                TrustPermissionCategory.PUBLIC_PROFILES))
                .isFalse();
    }

    @Test
    void outsiderCannotUseAnotherPersonsPermissions() {

        assertThat(policy.canReadCategory(
                outsider,
                owner,
                trustedPerson,
                TrustRelationshipState.ACTIVE,
                Set.of(TrustPermissionCategory.PUBLIC_PROFILES),
                TrustPermissionCategory.PUBLIC_PROFILES))
                .isFalse();
    }

    private Account activePerson(String email) {

        Account account = Account.pendingPerson(
                email, "password-hash", NOW);

        account.markEmailVerified(NOW);

        account.applyAdminDecision(
                ReviewDecision.APPROVE, NOW);

        return account;
    }
}