package cl.entrenos.plan.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.domain.ActivityStatus;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;

@Component
public class PersonalPlanPolicy {

    private static final Duration REMINDER_WINDOW =
            Duration.ofHours(2);

    private static final ZoneId SANTIAGO_ZONE =
            ZoneId.of("America/Santiago");

    public boolean isEligiblePerson(Account account) {

        return account != null
                && account.getAccountType() == AccountType.PERSON
                && account.isEligibleForAccess();
    }

    public boolean belongsToPerson(
            Account person,
            ActivityEnrollment enrollment
    ) {

        return isEligiblePerson(person)
                && enrollment != null
                && enrollment.getPerson() != null
                && person.getId() != null
                && Objects.equals(
                person.getId(),
                enrollment.getPerson().getId()
        );
    }

    public boolean isUpcomingActivity(
            Account person,
            ActivityEnrollment enrollment,
            Instant now
    ) {

        Objects.requireNonNull(now);

        if (!belongsToPerson(person, enrollment)) {
            return false;
        }

        if (enrollment.getStatus()
                != ActivityEnrollmentStatus.CONFIRMED) {
            return false;
        }

        Activity activity = enrollment.getActivity();

        return activity != null
                && activity.getStatus() == ActivityStatus.PUBLISHED
                && activity.getStartsAt() != null
                && activity.getStartsAt()
                .toInstant()
                .isAfter(now);
    }

    public boolean shouldShowReminderDot(
            Account person,
            ActivityEnrollment enrollment,
            boolean reminderEnabled,
            Instant now
    ) {

        Objects.requireNonNull(now);

        if (!reminderEnabled) {
            return false;
        }

        if (!isUpcomingActivity(person, enrollment, now)) {
            return false;
        }

        ZonedDateTime startsAt = enrollment.getActivity()
                .getStartsAt()
                .toInstant()
                .atZone(SANTIAGO_ZONE);

        ZonedDateTime currentTime = now.atZone(SANTIAGO_ZONE);

        ZonedDateTime reminderStartsAt =
                startsAt.minus(REMINDER_WINDOW);

        return !currentTime.isBefore(reminderStartsAt)
                && currentTime.isBefore(startsAt);
    }

    public boolean qualifiesForActivityProgress(
            Account person,
            ActivityEnrollment enrollment,
            Instant now
    ) {

        Objects.requireNonNull(now);

        if (!belongsToPerson(person, enrollment)) {
            return false;
        }

        if (enrollment.getStatus()
                != ActivityEnrollmentStatus.CONFIRMED) {
            return false;
        }

        Activity activity = enrollment.getActivity();

        if (activity == null
                || activity.getStartsAt() == null
                || activity.getDurationMinutes() <= 0) {
            return false;
        }

        if (activity.getStatus() != ActivityStatus.PUBLISHED
                && activity.getStatus() != ActivityStatus.COMPLETED) {
            return false;
        }

        Instant scheduledEnd = scheduledEnd(activity);

        return !now.isBefore(scheduledEnd);
    }

    public Instant scheduledEnd(Activity activity) {

        Objects.requireNonNull(activity);

        if (activity.getStartsAt() == null) {
            throw new IllegalArgumentException(
                    "La actividad debe tener una fecha de inicio."
            );
        }

        if (activity.getDurationMinutes() <= 0) {
            throw new IllegalArgumentException(
                    "La duración de la actividad debe ser positiva."
            );
        }

        return activity.getStartsAt()
                .toInstant()
                .plus(Duration.ofMinutes(
                        activity.getDurationMinutes()
                ));
    }

    public boolean qualifiesForFriendshipProgress(
            Account firstPerson,
            Account secondPerson,
            boolean mutuallyAccepted,
            Instant acceptedAt,
            Instant now
    ) {

        Objects.requireNonNull(now);

        return isEligiblePerson(firstPerson)
                && isEligiblePerson(secondPerson)
                && firstPerson.getId() != null
                && secondPerson.getId() != null
                && !Objects.equals(
                firstPerson.getId(),
                secondPerson.getId()
        )
                && mutuallyAccepted
                && acceptedAt != null
                && !acceptedAt.isAfter(now);
    }
}