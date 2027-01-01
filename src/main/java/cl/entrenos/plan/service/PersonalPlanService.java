package cl.entrenos.plan.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.NotificationPreferenceRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.plan.domain.GoalProgressEvent;
import cl.entrenos.plan.domain.GoalProgressEventType;
import cl.entrenos.plan.persistence.GoalProgressEventRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class PersonalPlanService {

    private static final ZoneId SANTIAGO_ZONE =
            ZoneId.of("America/Santiago");

    private final AccountRepository accountRepository;
    private final ActivityEnrollmentRepository enrollmentRepository;
    private final GoalProgressEventRepository progressRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final PersonalPlanPolicy policy;
    private final Clock clock;

    public PersonalPlanService(
            AccountRepository accountRepository,
            ActivityEnrollmentRepository enrollmentRepository,
            GoalProgressEventRepository progressRepository,
            NotificationPreferenceRepository preferenceRepository,
            PersonalPlanPolicy policy,
            Clock clock
    ) {
        this.accountRepository = accountRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.progressRepository = progressRepository;
        this.preferenceRepository = preferenceRepository;
        this.policy = policy;
        this.clock = clock;
    }

    @Transactional
    public PersonalPlanView getPersonalPlan(
            String authenticatedEmail
    ) {

        Account person = requireAndLockPerson(
                authenticatedEmail
        );

        Instant now = clock.instant();

        List<ActivityEnrollment> enrollments =
                enrollmentRepository.findAllForPerson(
                        person.getId()
                );

        registerCompletedActivities(
                person,
                enrollments,
                now
        );

        boolean reminderEnabled = preferenceRepository
                .findEventReminderEnabledByPersonId(
                        person.getId()
                )
                .orElse(false);

        List<UpcomingActivityView> upcomingActivities =
                enrollments.stream()
                        .filter(enrollment ->
                                policy.isUpcomingActivity(
                                        person,
                                        enrollment,
                                        now
                                )
                        )
                        .map(enrollment ->
                                toUpcomingActivity(
                                        person,
                                        enrollment,
                                        reminderEnabled,
                                        now
                                )
                        )
                        .sorted(
                                Comparator.comparing(
                                        activity ->
                                                activity.startsAt()
                                                        .toInstant()
                                )
                        )
                        .toList();

        long completedActivities =
                progressRepository
                        .countByPerson_IdAndEventType(
                                person.getId(),
                                GoalProgressEventType.ACTIVITY_COMPLETED
                        );

        long acceptedFriendships =
                progressRepository
                        .countByPerson_IdAndEventType(
                                person.getId(),
                                GoalProgressEventType.FRIENDSHIP_ACCEPTED
                        );

        PersonProfile profile = person.getPersonProfile();

        String personalGoal = profile == null
                ? null
                : profile.getPersonalGoal();

        return new PersonalPlanView(
                personalGoal,
                completedActivities,
                acceptedFriendships,
                reminderEnabled,
                upcomingActivities
        );
    }

    private void registerCompletedActivities(
            Account person,
            List<ActivityEnrollment> enrollments,
            Instant now
    ) {

        List<ActivityEnrollment> completed =
                enrollments.stream()
                        .filter(enrollment ->
                                policy.qualifiesForActivityProgress(
                                        person,
                                        enrollment,
                                        now
                                )
                        )
                        .toList();

        if (completed.isEmpty()) {
            return;
        }

        List<UUID> activityIds = completed.stream()
                .map(enrollment ->
                        enrollment.getActivity().getId()
                )
                .distinct()
                .toList();

        Set<UUID> registeredIds = new HashSet<>(
                progressRepository.findRegisteredSourceIds(
                        person.getId(),
                        GoalProgressEventType.ACTIVITY_COMPLETED,
                        activityIds
                )
        );

        List<GoalProgressEvent> newEvents =
                new ArrayList<>();

        OffsetDateTime createdAt =
                OffsetDateTime.ofInstant(
                        now,
                        ZoneOffset.UTC
                );

        for (ActivityEnrollment enrollment : completed) {

            Activity activity = enrollment.getActivity();

            if (!registeredIds.add(activity.getId())) {
                continue;
            }

            OffsetDateTime completedAt =
                    OffsetDateTime.ofInstant(
                            policy.scheduledEnd(activity),
                            ZoneOffset.UTC
                    );

            newEvents.add(
                    GoalProgressEvent.activityCompleted(
                            person,
                            activity.getId(),
                            completedAt,
                            createdAt
                    )
            );
        }

        if (!newEvents.isEmpty()) {

            progressRepository.saveAllAndFlush(
                    newEvents
            );
        }
    }

    private UpcomingActivityView toUpcomingActivity(
            Account person,
            ActivityEnrollment enrollment,
            boolean reminderEnabled,
            Instant now
    ) {

        Activity activity = enrollment.getActivity();

        boolean reminderDot = policy.shouldShowReminderDot(
                person,
                enrollment,
                reminderEnabled,
                now
        );

        OffsetDateTime localStartsAt =
                activity.getStartsAt()
                        .atZoneSameInstant(SANTIAGO_ZONE)
                        .toOffsetDateTime();

        return new UpcomingActivityView(
                activity.getId(),
                enrollment.getId(),
                activity.getTitle(),
                activity.getCategory(),
                localStartsAt,
                activity.getDurationMinutes(),
                activity.getLocation(),
                activity.getCommune(),
                reminderDot
        );
    }

    private Account requireAndLockPerson(
            String authenticatedEmail
    ) {

        String normalizedEmail =
                EmailAddressNormalizer.normalize(
                        authenticatedEmail
                );

        if (normalizedEmail.isBlank()) {
            throw forbidden();
        }

        Account account = accountRepository
                .findByEmailNormalized(normalizedEmail)
                .filter(policy::isEligiblePerson)
                .orElseThrow(this::forbidden);

        return accountRepository
                .findByIdForUpdate(account.getId())
                .filter(policy::isEligiblePerson)
                .orElseThrow(this::forbidden);
    }

    private ResponseStatusException forbidden() {

        return new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Se requiere una cuenta personal activa."
        );
    }

    public record PersonalPlanView(
            String personalGoal,
            long completedActivities,
            long acceptedFriendships,
            boolean eventReminderEnabled,
            List<UpcomingActivityView> upcomingActivities
    ) {

        public PersonalPlanView {
            upcomingActivities = List.copyOf(
                    upcomingActivities
            );
        }
    }

    public record UpcomingActivityView(
            UUID activityId,
            UUID enrollmentId,
            String title,
            String category,
            OffsetDateTime startsAt,
            int durationMinutes,
            String location,
            String commune,
            boolean reminderDot
    ) {
    }
}