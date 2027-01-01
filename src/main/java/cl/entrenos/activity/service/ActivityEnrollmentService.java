package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.NotificationPreferenceRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.AccountNotEligibleException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.ActivityCancelledException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.ActivityFullException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.ActivityNotPublishedException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.CancellationClosedException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.EnrollmentNotFoundException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.RegistrationClosedException;

@Service
public class ActivityEnrollmentService {

    private static final Duration REGISTRATION_CUTOFF =
            Duration.ofHours(2);

    private static final Duration REMINDER_WINDOW =
            Duration.ofHours(2);

    private final AccountRepository accountRepository;

    private final ActivityRepository activityRepository;

    private final ActivityEnrollmentRepository enrollmentRepository;

    private final NotificationPreferenceRepository
            preferenceRepository;

    private final Clock clock;

    public ActivityEnrollmentService(
            AccountRepository accountRepository,
            ActivityRepository activityRepository,
            ActivityEnrollmentRepository enrollmentRepository,
            NotificationPreferenceRepository preferenceRepository,
            Clock clock
    ) {

        this.accountRepository = accountRepository;
        this.activityRepository = activityRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.preferenceRepository = preferenceRepository;
        this.clock = clock;
    }

    @Transactional
    public RegistrationResult register(
            String authenticatedEmail,
            UUID activityId
    ) {

        Account person = requireEligiblePerson(
                authenticatedEmail
        );

        Activity activity = activityRepository
                .findByIdForUpdate(activityId)
                .orElseThrow(ActivityNotFoundException::new);

        if (activity.getStatus() != ActivityStatus.PUBLISHED) {

            throw new ActivityNotPublishedException();
        }

        Instant nowInstant = clock.instant();

        OffsetDateTime now = OffsetDateTime.ofInstant(
                nowInstant,
                ZoneOffset.UTC
        );

        var existing = enrollmentRepository
                .findByPerson_IdAndActivity_Id(
                        person.getId(),
                        activityId
                );

        if (existing.filter(enrollment ->
                enrollment.getStatus()
                        == ActivityEnrollmentStatus.CONFIRMED
        ).isPresent()) {

            ActivityEnrollment enrollment =
                    existing.orElseThrow();

            long occupied = enrollmentRepository
                    .countByActivity_IdAndStatus(
                            activityId,
                            ActivityEnrollmentStatus.CONFIRMED
                    );

            return new RegistrationResult(
                    toResponse(
                            person,
                            enrollment,
                            Math.toIntExact(occupied),
                            nowInstant,
                            remindersEnabled(person)
                    ),
                    false
            );
        }

        if (!activity.getStartsAt()
                .toInstant()
                .minus(REGISTRATION_CUTOFF)
                .isAfter(nowInstant)) {

            throw new RegistrationClosedException();
        }

        long occupiedBefore = enrollmentRepository
                .countByActivity_IdAndStatus(
                        activityId,
                        ActivityEnrollmentStatus.CONFIRMED
                );

        if (occupiedBefore >= activity.getCapacity()) {

            throw new ActivityFullException();
        }

        boolean created = existing.isEmpty();

        ActivityEnrollment enrollment = existing.orElseGet(
                () -> new ActivityEnrollment(
                        person,
                        activity,
                        now
                )
        );

        if (!created) {

            enrollment.confirmAgain(now);
        }

        enrollmentRepository.saveAndFlush(enrollment);

        int occupiedAfter = Math.toIntExact(
                occupiedBefore + 1
        );

        return new RegistrationResult(
                toResponse(
                        person,
                        enrollment,
                        occupiedAfter,
                        nowInstant,
                        remindersEnabled(person)
                ),
                created
        );
    }

    @Transactional
    public ActivityEnrollmentResponse cancelParticipation(
            String authenticatedEmail,
            UUID activityId
    ) {

        Account person = requireEligiblePerson(
                authenticatedEmail
        );

        Activity activity = activityRepository
                .findByIdForUpdate(activityId)
                .orElseThrow(ActivityNotFoundException::new);

        ActivityEnrollment enrollment = enrollmentRepository
                .findByPerson_IdAndActivity_Id(
                        person.getId(),
                        activityId
                )
                .orElseThrow(EnrollmentNotFoundException::new);

        Instant nowInstant = clock.instant();

        int occupiedSlots = Math.toIntExact(
                enrollmentRepository.countByActivity_IdAndStatus(
                        activityId,
                        ActivityEnrollmentStatus.CONFIRMED
                )
        );

        if (enrollment.getStatus()
                == ActivityEnrollmentStatus.CANCELLED) {

            return toResponse(
                    person,
                    enrollment,
                    occupiedSlots,
                    nowInstant,
                    false
            );
        }

        if (activity.getStatus() == ActivityStatus.CANCELLED) {
            throw new ActivityCancelledException();
        }

        if (activity.getStatus() != ActivityStatus.PUBLISHED) {
            throw new ActivityNotPublishedException();
        }

        Instant cancellationDeadline = activity.getStartsAt()
                .toInstant()
                .minus(REGISTRATION_CUTOFF);

        if (nowInstant.isAfter(cancellationDeadline)) {
            throw new CancellationClosedException();
        }

        enrollment.markCancelled(
                OffsetDateTime.ofInstant(
                        nowInstant,
                        ZoneOffset.UTC
                )
        );

        enrollmentRepository.saveAndFlush(enrollment);

        int occupiedAfter = Math.toIntExact(
                enrollmentRepository.countByActivity_IdAndStatus(
                        activityId,
                        ActivityEnrollmentStatus.CONFIRMED
                )
        );

        return toResponse(
                person,
                enrollment,
                occupiedAfter,
                nowInstant,
                false
        );
    }

    @Transactional(readOnly = true)
    public List<ActivityEnrollmentResponse> getOwnEnrollments(
            String authenticatedEmail
    ) {

        Account person = requireEligiblePerson(
                authenticatedEmail
        );

        List<ActivityEnrollment> enrollments =
                enrollmentRepository.findAllForPerson(
                        person.getId()
                );

        if (enrollments.isEmpty()) {
            return List.of();
        }

        Collection<UUID> activityIds = enrollments.stream()
                .map(enrollment ->
                        enrollment.getActivity().getId()
                )
                .distinct()
                .toList();

        Map<UUID, Long> occupiedByActivity =
                enrollmentRepository
                        .countOccupiedByActivityIds(
                                activityIds,
                                ActivityEnrollmentStatus.CONFIRMED
                        )
                        .stream()
                        .collect(Collectors.toMap(
                                row -> row.getActivityId(),
                                row -> row.getOccupiedSlots(),
                                Long::sum
                        ));

        Instant now = clock.instant();

        boolean reminderEnabled = remindersEnabled(person);

        return enrollments.stream()
                .map(enrollment -> toResponse(
                        person,
                        enrollment,
                        Math.toIntExact(
                                occupiedByActivity.getOrDefault(
                                        enrollment.getActivity().getId(),
                                        0L
                                )
                        ),
                        now,
                        reminderEnabled
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public ReminderSummary getUnreadReminderSummary(
            String authenticatedEmail
    ) {

        Account person = requireEligiblePerson(
                authenticatedEmail
        );

        if (!remindersEnabled(person)) {

            return new ReminderSummary(0);
        }

        OffsetDateTime now = nowUtc();

        long pendingCount = enrollmentRepository
                .countUnreadCurrentReminders(
                        person.getId(),
                        now,
                        now.plus(REMINDER_WINDOW)
                );

        return new ReminderSummary(pendingCount);
    }

    @Transactional
    public RemindersViewedResult markCurrentRemindersViewed(
            String authenticatedEmail
    ) {

        Account person = requireEligiblePerson(
                authenticatedEmail
        );

        if (!remindersEnabled(person)) {

            return new RemindersViewedResult(0);
        }

        OffsetDateTime now = nowUtc();

        int markedCount = enrollmentRepository
                .markCurrentRemindersViewed(
                        person.getId(),
                        now,
                        now.plus(REMINDER_WINDOW)
                );

        return new RemindersViewedResult(markedCount);
    }

    private boolean remindersEnabled(Account person) {

        return preferenceRepository
                .findEventReminderEnabledByPersonId(
                        person.getId()
                )
                .orElse(false);
    }

    private Account requireEligiblePerson(
            String authenticatedEmail
    ) {

        if (authenticatedEmail == null
                || authenticatedEmail.isBlank()) {

            throw new AccountNotEligibleException();
        }

        String normalizedEmail =
                EmailAddressNormalizer.normalize(
                        authenticatedEmail
                );

        return accountRepository
                .findByEmailNormalized(normalizedEmail)
                .filter(account ->
                        account.getAccountType() == AccountType.PERSON
                                && account.isEligibleForAccess()
                )
                .orElseThrow(AccountNotEligibleException::new);
    }

    private ActivityEnrollmentResponse toResponse(
            Account person,
            ActivityEnrollment enrollment,
            int occupiedSlots,
            Instant now,
            boolean reminderEnabled
    ) {

        Activity activity = enrollment.getActivity();

        boolean needsSoonIndicator = ActivityReminderPolicy
                .shouldShowParticipantReminder(
                        person,
                        enrollment,
                        reminderEnabled,
                        now
                );

        boolean reminderUnread = needsSoonIndicator
                && enrollment.getReminderViewedAt() == null;

        int availableSlots = Math.max(
                0,
                activity.getCapacity() - occupiedSlots
        );

        ActivityEnrollmentResponse.ActivitySummary activitySummary =
                new ActivityEnrollmentResponse.ActivitySummary(
                        activity.getId(),
                        activity.getTitle(),
                        activity.getCategory(),
                        activity.getStartsAt(),
                        activity.getDurationMinutes(),
                        activity.getCapacity(),
                        activity.getLocation(),
                        activity.getCommune()
                );

        return new ActivityEnrollmentResponse(
                enrollment.getId(),
                enrollment.getStatus(),
                activitySummary,
                occupiedSlots,
                availableSlots,
                needsSoonIndicator,
                reminderUnread
        );
    }

    private OffsetDateTime nowUtc() {

        return OffsetDateTime.ofInstant(
                clock.instant(),
                ZoneOffset.UTC
        );
    }

    public record RegistrationResult(
            ActivityEnrollmentResponse enrollment,
            boolean created
    ) {
    }

    public record ReminderSummary(
            long pendingCount
    ) {
    }

    public record RemindersViewedResult(
            int markedCount
    ) {
    }
}