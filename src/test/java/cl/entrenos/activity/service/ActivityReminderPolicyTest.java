package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ActivityReminderPolicyTest {

    private static final Instant NOW =
            Instant.parse("2026-12-31T12:00:00Z");

    private Account person;
    private Account creator;
    private Account outsider;
    private Account organization;

    @BeforeEach
    void setUp() {

        person = activePerson("persona@ejemplo.cl");

        creator = activePerson("creador@ejemplo.cl");

        outsider = activePerson("externo@ejemplo.cl");

        organization = Account.pendingOrganization(
                "organizacion@ejemplo.cl",
                "hash",
                dateTime(NOW.minus(30, ChronoUnit.DAYS))
        );

        organization.applyOrganizationDecision(
                ReviewDecision.APPROVE
        );
    }

    @Test
    void participantReminderStartsExactlyTwoHoursBeforeActivity() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(2, ChronoUnit.HOURS)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        true,
                        NOW
                )).isTrue();
    }

    @Test
    void participantReminderIsHiddenBeforeTwoHourWindow() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(2, ChronoUnit.HOURS)
                        .plusSeconds(1)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        true,
                        NOW
                )).isFalse();
    }

    @Test
    void participantReminderIsVisibleInsideWindow() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(30, ChronoUnit.MINUTES)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        true,
                        NOW
                )).isTrue();
    }

    @Test
    void disabledParticipantReminderIsHidden() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(1, ChronoUnit.HOURS)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        false,
                        NOW
                )).isFalse();
    }

    @Test
    void participantReminderDisappearsAtActivityStart() {

        ActivityEnrollment enrollment = enrollmentAt(NOW);

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        true,
                        NOW
                )).isFalse();
    }

    @Test
    void participantReminderDisappearsAfterActivityStart() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.minusSeconds(1)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        true,
                        NOW
                )).isFalse();
    }

    @Test
    void cancelledEnrollmentDoesNotShowReminder() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(1, ChronoUnit.HOURS)
        );

        enrollment.markCancelled(
                dateTime(NOW.minus(2, ChronoUnit.HOURS))
        );

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        true,
                        NOW
                )).isFalse();
    }

    @Test
    void cancelledActivityDoesNotShowParticipantReminder() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(1, ChronoUnit.HOURS)
        );

        enrollment.getActivity().cancelByCreator();

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        true,
                        NOW
                )).isFalse();
    }

    @Test
    void anotherPersonCannotSeeParticipantReminder() {

        ActivityEnrollment enrollment = enrollmentAt(
                NOW.plus(1, ChronoUnit.HOURS)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        outsider,
                        enrollment,
                        true,
                        NOW
                )).isFalse();
    }

    @Test
    void creatorReminderStartsExactlyTwentyFourHoursBeforeActivity() {

        Activity activity = activityAt(
                creator,
                NOW.plus(24, ChronoUnit.HOURS)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        creator,
                        activity,
                        NOW
                )).isTrue();
    }

    @Test
    void creatorReminderIsHiddenBeforeTwentyFourHourWindow() {

        Activity activity = activityAt(
                creator,
                NOW.plus(24, ChronoUnit.HOURS)
                        .plusSeconds(1)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        creator,
                        activity,
                        NOW
                )).isFalse();
    }

    @Test
    void creatorReminderIsVisibleInsideWindow() {

        Activity activity = activityAt(
                creator,
                NOW.plus(12, ChronoUnit.HOURS)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        creator,
                        activity,
                        NOW
                )).isTrue();
    }

    @Test
    void organizationalCreatorCanReceiveReminder() {

        Activity activity = activityAt(
                organization,
                NOW.plus(10, ChronoUnit.HOURS)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        organization,
                        activity,
                        NOW
                )).isTrue();
    }

    @Test
    void creatorReminderDisappearsAtActivityStart() {

        Activity activity = activityAt(creator, NOW);

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        creator,
                        activity,
                        NOW
                )).isFalse();
    }

    @Test
    void creatorReminderDisappearsAfterActivityStart() {

        Activity activity = activityAt(
                creator,
                NOW.minus(1, ChronoUnit.HOURS)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        creator,
                        activity,
                        NOW
                )).isFalse();
    }

    @Test
    void cancelledActivityDoesNotShowCreatorReminder() {

        Activity activity = activityAt(
                creator,
                NOW.plus(12, ChronoUnit.HOURS)
        );

        activity.cancelByCreator();

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        creator,
                        activity,
                        NOW
                )).isFalse();
    }

    @Test
    void anotherCreatorCannotSeeReminder() {

        Activity activity = activityAt(
                creator,
                NOW.plus(6, ChronoUnit.HOURS)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        outsider,
                        activity,
                        NOW
                )).isFalse();
    }

    @Test
    void pendingCreatorCannotReceiveReminder() {

        Account pending = Account.pendingPerson(
                "pendiente@ejemplo.cl",
                "hash",
                dateTime(NOW)
        );

        Activity activity = activityAt(
                pending,
                NOW.plus(5, ChronoUnit.HOURS)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        pending,
                        activity,
                        NOW
                )).isFalse();
    }

    @Test
    void administratorCannotReceiveCreatorReminder() {

        Account admin = Account.initialAdmin(
                "admin@ejemplo.cl",
                "hash",
                dateTime(NOW)
        );

        Activity activity = activityAt(
                admin,
                NOW.plus(5, ChronoUnit.HOURS)
        );

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        admin,
                        activity,
                        NOW
                )).isFalse();
    }

    @Test
    void creatorAndParticipantUseDifferentReminderWindows() {

        Activity activity = activityAt(
                creator,
                NOW.plus(12, ChronoUnit.HOURS)
        );

        ActivityEnrollment enrollment =
                new ActivityEnrollment(
                        person,
                        activity,
                        dateTime(NOW.minus(2, ChronoUnit.DAYS))
                );

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        creator,
                        activity,
                        NOW
                )).isTrue();

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        true,
                        NOW
                )).isFalse();
    }

    @Test
    void creatorReminderDoesNotDependOnParticipantPreference() {

        Activity activity = activityAt(
                creator,
                NOW.plus(1, ChronoUnit.HOURS)
        );

        ActivityEnrollment enrollment =
                new ActivityEnrollment(
                        person,
                        activity,
                        dateTime(NOW.minus(2, ChronoUnit.DAYS))
                );

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        creator,
                        activity,
                        NOW
                )).isTrue();

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        false,
                        NOW
                )).isFalse();
    }

    @Test
    void nullActivityDoesNotGenerateCreatorReminder() {

        assertThat(ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        creator,
                        null,
                        NOW
                )).isFalse();
    }

    @Test
    void nullEnrollmentDoesNotGenerateParticipantReminder() {

        assertThat(ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        null,
                        true,
                        NOW
                )).isFalse();
    }

    private ActivityEnrollment enrollmentAt(
            Instant startsAt
    ) {

        Activity activity = activityAt(
                creator,
                startsAt
        );

        return new ActivityEnrollment(
                person,
                activity,
                dateTime(startsAt.minus(2, ChronoUnit.DAYS))
        );
    }

    private Activity activityAt(
            Account owner,
            Instant startsAt
    ) {

        return new Activity(
                owner,
                "Actividad de prueba RF21",
                "Socialización",
                "Prueba de recordatorios",
                dateTime(startsAt),
                60,
                20,
                "Centro comunitario",
                Set.of(),
                dateTime(startsAt.minus(3, ChronoUnit.DAYS))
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