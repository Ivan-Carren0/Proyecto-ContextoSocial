package cl.entrenos.plan;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.plan.service.PersonalPlanPolicy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PersonalPlanPolicyTest {

    private static final Instant NOW =
            Instant.parse("2026-12-31T12:00:00Z");

    private final PersonalPlanPolicy policy =
            new PersonalPlanPolicy();

    private Account person;
    private Account otherPerson;
    private Account creator;

    @BeforeEach
    void setUp() {

        person = activePerson("persona@ejemplo.cl");

        otherPerson = activePerson("otra@ejemplo.cl");

        creator = activePerson("creador@ejemplo.cl");
    }

    @Test
    void activePersonCanAccessPersonalPlan() {

        assertThat(policy.isEligiblePerson(person))
                .isTrue();
    }

    @Test
    void pendingPersonCannotAccessPersonalPlan() {

        Account pending = Account.pendingPerson(
                "pendiente@ejemplo.cl",
                "hash",
                dateTime(NOW)
        );

        assertThat(policy.isEligiblePerson(pending))
                .isFalse();
    }

    @Test
    void organizationCannotAccessPersonalPlan() {

        Account organization = Account.pendingOrganization(
                "organizacion@ejemplo.cl",
                "hash",
                dateTime(NOW)
        );

        organization.applyOrganizationDecision(
                ReviewDecision.APPROVE
        );

        assertThat(policy.isEligiblePerson(organization))
                .isFalse();
    }

    @Test
    void administratorCannotAccessPersonalPlan() {

        Account admin = Account.initialAdmin(
                "admin@ejemplo.cl",
                "hash",
                dateTime(NOW)
        );

        assertThat(policy.isEligiblePerson(admin))
                .isFalse();
    }

    @Test
    void confirmedFutureActivityAppearsInPlan() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(3, ChronoUnit.HOURS)
        );

        assertThat(policy.isUpcomingActivity(
                person, enrollment, NOW
        )).isTrue();
    }

    @Test
    void anotherPersonsEnrollmentIsNotVisible() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(3, ChronoUnit.HOURS)
        );

        assertThat(policy.isUpcomingActivity(
                otherPerson, enrollment, NOW
        )).isFalse();
    }

    @Test
    void cancelledEnrollmentDoesNotAppearInPlan() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(1, ChronoUnit.HOURS)
        );

        enrollment.markCancelled(dateTime(NOW));

        assertThat(policy.isUpcomingActivity(
                person, enrollment, NOW
        )).isFalse();
    }

    @Test
    void cancelledActivityDoesNotAppearInPlan() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(1, ChronoUnit.HOURS)
        );

        enrollment.getActivity().cancelByCreator();

        assertThat(policy.isUpcomingActivity(
                person, enrollment, NOW
        )).isFalse();
    }

    @Test
    void startedActivityDoesNotAppearAsUpcoming() {

        ActivityEnrollment enrollment = enrollmentAt(NOW);

        assertThat(policy.isUpcomingActivity(
                person, enrollment, NOW
        )).isFalse();
    }

    @Test
    void reminderIsHiddenBeforeTwoHourWindow() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(2, ChronoUnit.HOURS)
                        .plusSeconds(1)
        );

        assertThat(policy.shouldShowReminderDot(
                person, enrollment, true, NOW
        )).isFalse();
    }

    @Test
    void reminderAppearsExactlyTwoHoursBeforeStart() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(2, ChronoUnit.HOURS)
        );

        assertThat(policy.shouldShowReminderDot(
                person, enrollment, true, NOW
        )).isTrue();
    }

    @Test
    void reminderAppearsInsideTwoHourWindow() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(30, ChronoUnit.MINUTES)
        );

        assertThat(policy.shouldShowReminderDot(
                person, enrollment, true, NOW
        )).isTrue();
    }

    @Test
    void disabledReminderDoesNotShowIndicator() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(1, ChronoUnit.HOURS)
        );

        assertThat(policy.shouldShowReminderDot(
                person, enrollment, false, NOW
        )).isFalse();
    }

    @Test
    void reminderDisappearsExactlyAtStart() {

        ActivityEnrollment enrollment = enrollmentAt(NOW);

        assertThat(policy.shouldShowReminderDot(
                person, enrollment, true, NOW
        )).isFalse();
    }

    @Test
    void cancelledEnrollmentDoesNotShowReminder() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(1, ChronoUnit.HOURS)
        );

        enrollment.markCancelled(dateTime(NOW));

        assertThat(policy.shouldShowReminderDot(
                person, enrollment, true, NOW
        )).isFalse();
    }

    @Test
    void cancelledActivityDoesNotShowReminder() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(1, ChronoUnit.HOURS)
        );

        enrollment.getActivity().cancelByCreator();

        assertThat(policy.shouldShowReminderDot(
                person, enrollment, true, NOW
        )).isFalse();
    }

    @Test
    void activityInProgressDoesNotGenerateProgress() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.minus(30, ChronoUnit.MINUTES)
        );

        assertThat(policy.qualifiesForActivityProgress(
                person, enrollment, NOW
        )).isFalse();
    }

    @Test
    void activityGeneratesProgressAtScheduledEnd() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.minus(60, ChronoUnit.MINUTES)
        );

        assertThat(policy.qualifiesForActivityProgress(
                person, enrollment, NOW
        )).isTrue();
    }

    @Test
    void finishedActivityGeneratesProgress() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.minus(3, ChronoUnit.HOURS)
        );

        assertThat(policy.qualifiesForActivityProgress(
                person, enrollment, NOW
        )).isTrue();
    }

    @Test
    void cancelledEnrollmentNeverGeneratesProgress() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.minus(3, ChronoUnit.HOURS)
        );

        enrollment.markCancelled(
                dateTime(NOW.minus(4, ChronoUnit.HOURS))
        );

        assertThat(policy.qualifiesForActivityProgress(
                person, enrollment, NOW
        )).isFalse();
    }

    @Test
    void cancelledActivityNeverGeneratesProgress() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.minus(3, ChronoUnit.HOURS)
        );

        enrollment.getActivity().cancelByCreator();

        assertThat(policy.qualifiesForActivityProgress(
                person, enrollment, NOW
        )).isFalse();
    }

    @Test
    void anotherPersonsActivityDoesNotGenerateProgress() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.minus(3, ChronoUnit.HOURS)
        );

        assertThat(policy.qualifiesForActivityProgress(
                otherPerson, enrollment, NOW
        )).isFalse();
    }

    @Test
    void scheduledEndUsesActivityDuration() {

        ActivityEnrollment enrollment = enrollmentAt(NOW);

        assertThat(policy.scheduledEnd(
                enrollment.getActivity()
        )).isEqualTo(NOW.plus(60, ChronoUnit.MINUTES));
    }

    @Test
    void acceptedFriendshipGeneratesProgress() {

        assertThat(policy.qualifiesForFriendshipProgress(
                person,
                otherPerson,
                true,
                NOW.minusSeconds(60),
                NOW
        )).isTrue();
    }

    @Test
    void pendingFriendshipDoesNotGenerateProgress() {

        assertThat(policy.qualifiesForFriendshipProgress(
                person,
                otherPerson,
                false,
                null,
                NOW
        )).isFalse();
    }

    @Test
    void friendshipWithSamePersonDoesNotGenerateProgress() {

        assertThat(policy.qualifiesForFriendshipProgress(
                person,
                person,
                true,
                NOW,
                NOW
        )).isFalse();
    }

    @Test
    void futureFriendshipAcceptanceDoesNotGenerateProgress() {

        assertThat(policy.qualifiesForFriendshipProgress(
                person,
                otherPerson,
                true,
                NOW.plusSeconds(60),
                NOW
        )).isFalse();
    }

    private ActivityEnrollment enrollmentAt(Instant startsAt) {

        OffsetDateTime createdAt = dateTime(
                startsAt.minus(2, ChronoUnit.DAYS)
        );

        Activity activity = new Activity(
                creator,
                "Actividad de prueba",
                "Socialización",
                "Actividad para comprobar el plan personal",
                dateTime(startsAt),
                60,
                20,
                "Centro comunitario",
                Set.of(),
                createdAt
        );

        return new ActivityEnrollment(
                person,
                activity,
                createdAt.plusHours(1)
        );
    }

    private Account activePerson(String email) {

        OffsetDateTime createdAt = dateTime(
                NOW.minus(30, ChronoUnit.DAYS)
        );

        Account account = Account.pendingPerson(
                email,
                "hash",
                createdAt
        );

        account.applyAdminDecision(
                ReviewDecision.APPROVE,
                createdAt
        );

        account.markEmailVerified(createdAt);

        return account;
    }

    private OffsetDateTime dateTime(Instant instant) {

        return OffsetDateTime.ofInstant(
                instant,
                ZoneOffset.UTC
        );
    }
}