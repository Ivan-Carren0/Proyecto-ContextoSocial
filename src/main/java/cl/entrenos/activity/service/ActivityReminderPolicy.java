package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.domain.ActivityStatus;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;

public final class ActivityReminderPolicy {

    private static final Duration PARTICIPANT_WINDOW =
            Duration.ofHours(2);

    private static final Duration CREATOR_WINDOW =
            Duration.ofHours(24);

    private static final ZoneId SANTIAGO_ZONE =
            ZoneId.of("America/Santiago");

    private ActivityReminderPolicy() {
    }

    public static boolean shouldShowParticipantReminder(
            Account person,
            ActivityEnrollment enrollment,
            boolean reminderEnabled,
            Instant now
    ) {

        Objects.requireNonNull(now);

        if (!reminderEnabled) {
            return false;
        }

        if (!isEligiblePerson(person)) {
            return false;
        }

        if (enrollment == null
                || enrollment.getPerson() == null
                || person.getId() == null) {
            return false;
        }

        if (!Objects.equals(
                person.getId(),
                enrollment.getPerson().getId()
        )) {
            return false;
        }

        if (enrollment.getStatus()
                != ActivityEnrollmentStatus.CONFIRMED) {
            return false;
        }

        return isInsideReminderWindow(
                enrollment.getActivity(),
                now,
                PARTICIPANT_WINDOW
        );
    }

    public static boolean shouldShowCreatorReminder(
            Account creator,
            Activity activity,
            Instant now
    ) {

        Objects.requireNonNull(now);

        if (!isEligibleCreator(creator)) {
            return false;
        }

        if (activity == null
                || activity.getCreator() == null
                || creator.getId() == null) {
            return false;
        }

        if (!Objects.equals(
                creator.getId(),
                activity.getCreator().getId()
        )) {
            return false;
        }

        return isInsideReminderWindow(
                activity,
                now,
                CREATOR_WINDOW
        );
    }

    private static boolean isInsideReminderWindow(
            Activity activity,
            Instant now,
            Duration window
    ) {

        if (activity == null
                || activity.getStatus() != ActivityStatus.PUBLISHED
                || activity.getStartsAt() == null) {
            return false;
        }

        ZonedDateTime startsAt = activity
                .getStartsAt()
                .toInstant()
                .atZone(SANTIAGO_ZONE);

        ZonedDateTime currentTime =
                now.atZone(SANTIAGO_ZONE);

        ZonedDateTime reminderStartsAt =
                startsAt.minus(window);

        return !currentTime.isBefore(reminderStartsAt)
                && currentTime.isBefore(startsAt);
    }

    private static boolean isEligiblePerson(
            Account account
    ) {

        return account != null
                && account.getAccountType() == AccountType.PERSON
                && account.isEligibleForAccess();
    }

    private static boolean isEligibleCreator(
            Account account
    ) {

        if (account == null
                || !account.isEligibleForAccess()) {
            return false;
        }

        return account.getAccountType() == AccountType.PERSON
                || account.getAccountType()
                == AccountType.ORGANIZATION;
    }
}