package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.service.SupportNeedsAccessPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SupportNeedsAccessPolicyTest {

    private static final OffsetDateTime NOW =
            OffsetDateTime.parse("2026-12-31T12:00:00Z");

    private final SupportNeedsAccessPolicy policy =
            new SupportNeedsAccessPolicy();

    private Account person;
    private Account organizer;
    private Activity activity;
    private ActivityEnrollment enrollment;

    @BeforeEach
    void setUp() {
        person = activePerson("persona@example.com");
        organizer = activePerson("organizador@example.com");

        activity = createActivity(organizer);

        enrollment = new ActivityEnrollment(
                person, activity, NOW);
    }

    @Test
    void participantCanChangeOwnConsent() {
        assertThat(policy.canChangeConsent(
                person, enrollment, NOW))
                .isTrue();
    }

    @Test
    void anotherPersonCannotChangeConsent() {
        Account anotherPerson =
                activePerson("otra@example.com");

        assertThat(policy.canChangeConsent(
                anotherPerson, enrollment, NOW))
                .isFalse();
    }

    @Test
    void organizerCanViewSupportNeedsWithConsent() {
        assertThat(policy.canViewSupportNeeds(
                organizer, enrollment, true, false, NOW))
                .isTrue();
    }

    @Test
    void organizerCannotViewSupportNeedsWithoutConsent() {
        assertThat(policy.canViewSupportNeeds(
                organizer, enrollment, false, false, NOW))
                .isFalse();
    }

    @Test
    void anotherParticipantCannotViewSupportNeeds() {
        Account anotherParticipant =
                activePerson("participante@example.com");

        assertThat(policy.canViewSupportNeeds(
                anotherParticipant, enrollment, true, false, NOW))
                .isFalse();
    }

    @Test
    void administratorCannotViewSupportNeeds() {
        Account admin = Account.initialAdmin(
                "admin@example.com", "password-hash", NOW);

        assertThat(policy.canViewSupportNeeds(
                admin, enrollment, true, false, NOW))
                .isFalse();
    }

    @Test
    void cancelledEnrollmentRemovesAccess() {
        enrollment.markCancelled(NOW.plusMinutes(10));

        assertThat(policy.canViewSupportNeeds(
                organizer,
                enrollment,
                true,
                false,
                NOW.plusMinutes(11)))
                .isFalse();
    }

    @Test
    void cancelledEnrollmentCannotChangeConsent() {
        enrollment.markCancelled(NOW.plusMinutes(10));

        assertThat(policy.canChangeConsent(
                person, enrollment, NOW.plusMinutes(11)))
                .isFalse();
    }

    @Test
    void organizerCanViewSupportNeedsDuringActivity() {
        assertThat(policy.canViewSupportNeeds(
                organizer,
                enrollment,
                true,
                false,
                activity.getStartsAt().plusMinutes(30)))
                .isTrue();
    }

    @Test
    void accessExpiresAtExactActivityEnd() {
        OffsetDateTime endsAt = activity.getStartsAt()
                .plusMinutes(activity.getDurationMinutes());

        assertThat(policy.canViewSupportNeeds(
                organizer,
                enrollment,
                true,
                false,
                endsAt))
                .isFalse();
    }

    @Test
    void cancelledActivityPreventsAccess() {
        activity.cancelForOrganizationRevocation(
                NOW.plusMinutes(10));

        assertThat(policy.canViewSupportNeeds(
                organizer,
                enrollment,
                true,
                false,
                NOW.plusMinutes(11)))
                .isFalse();
    }

    @Test
    void verifiedOrganizationCanViewSupportNeeds() {
        Account organization = Account.pendingOrganization(
                "organizacion@example.com",
                "password-hash",
                NOW);

        organization.applyOrganizationDecision(
                ReviewDecision.APPROVE);

        Activity organizationActivity =
                createActivity(organization);

        ActivityEnrollment organizationEnrollment =
                new ActivityEnrollment(
                        person, organizationActivity, NOW);

        assertThat(policy.canViewSupportNeeds(
                organization,
                organizationEnrollment,
                true,
                true,
                NOW))
                .isTrue();

        assertThat(policy.canViewSupportNeeds(
                organization,
                organizationEnrollment,
                true,
                false,
                NOW))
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

    private Activity createActivity(Account creator) {
        return new Activity(
                creator,
                "Actividad comunitaria",
                "Socialización",
                "Actividad de prueba",
                NOW.plusHours(24),
                60,
                10,
                "Temuco",
                Set.of(),
                NOW);
    }
}