package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.domain.ActivityStatus;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

@Component
public class SupportNeedsAccessPolicy {

    public boolean canChangeConsent(
            Account requester,
            ActivityEnrollment enrollment,
            OffsetDateTime now) {

        if (!isCurrentEnrollment(enrollment, now)
                || requester == null
                || !requester.isEligibleForAccess()
                || requester.getAccountType() != AccountType.PERSON) {
            return false;
        }

        return requester.getId().equals(
                enrollment.getPerson().getId());
    }

    public boolean canViewSupportNeeds(
            Account requester,
            ActivityEnrollment enrollment,
            boolean shareSupportNeeds,
            boolean organizationVerified,
            OffsetDateTime now) {

        if (!shareSupportNeeds
                || !isCurrentEnrollment(enrollment, now)
                || requester == null
                || !requester.isEligibleForAccess()) {
            return false;
        }

        Activity activity = enrollment.getActivity();

        if (!requester.getId().equals(
                activity.getCreator().getId())) {
            return false;
        }

        return switch (requester.getAccountType()) {
            case PERSON -> true;
            case ORGANIZATION -> organizationVerified;
            case ADMIN -> false;
        };
    }

    private boolean isCurrentEnrollment(
            ActivityEnrollment enrollment,
            OffsetDateTime now) {

        if (enrollment == null || now == null) {
            return false;
        }

        if (enrollment.getStatus()
                != ActivityEnrollmentStatus.CONFIRMED) {
            return false;
        }

        Account person = enrollment.getPerson();

        if (!person.isEligibleForAccess()
                || person.getAccountType() != AccountType.PERSON) {
            return false;
        }

        Activity activity = enrollment.getActivity();

        if (activity.getStatus() != ActivityStatus.PUBLISHED) {
            return false;
        }

        OffsetDateTime endsAt = activity.getStartsAt()
                .plusMinutes(activity.getDurationMinutes());

        return !now.isBefore(enrollment.getRegisteredAt())
                && now.isBefore(endsAt);
    }
}