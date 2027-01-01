package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityCancellationNotice;
import cl.entrenos.activity.domain.ActivityCoordinates;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.persistence.ActivityCancellationNoticeRepository;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityParticipantProjection;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.trust.persistence.AccountBlockRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static cl.entrenos.activity.service.ActivityManagementExceptions.ActivityNotEditableException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.ActivityNotFoundException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.CancellationClosedException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.CapacityBelowConfirmedException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.ParticipantRosterUnavailableException;

@Service
public class ActivityManagementService {

    private static final Duration CANCELLATION_CUTOFF =
            Duration.ofHours(24);

    private final ActivityCreationService creationService;
    private final ActivityRepository activityRepository;
    private final ActivityEnrollmentRepository enrollmentRepository;
    private final ActivityCancellationNoticeRepository noticeRepository;
    private final OrganizationPostService organizationPostService;
    private final AccountBlockRepository accountBlockRepository;
    private final Clock clock;

    public ActivityManagementService(
            ActivityCreationService creationService,
            ActivityRepository activityRepository,
            ActivityEnrollmentRepository enrollmentRepository,
            ActivityCancellationNoticeRepository noticeRepository,
            OrganizationPostService organizationPostService,
            AccountBlockRepository accountBlockRepository,
            Clock clock
    ) {

        this.creationService = creationService;
        this.activityRepository = activityRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.noticeRepository = noticeRepository;
        this.organizationPostService = organizationPostService;
        this.accountBlockRepository = accountBlockRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ActivityManagementView> getOwnActivities(
            String authenticatedEmail
    ) {

        Account creator = creationService.getAuthorizedCreator(
                authenticatedEmail
        );

        List<Activity> activities = activityRepository
                .findByCreator_IdOrderByStartsAtAsc(
                        creator.getId()
                );

        if (activities.isEmpty()) {
            return List.of();
        }

        Map<UUID, Long> confirmedByActivity =
                confirmedCounts(activities);

        Instant now = clock.instant();

        return activities.stream()
                .map(activity -> toView(
                        creator,
                        activity,
                        confirmedByActivity.getOrDefault(
                                activity.getId(),
                                0L
                        ),
                        now
                ))
                .toList();
    }

    @Transactional
    public ActivityManagementView updateOwnActivity(
            String authenticatedEmail,
            UUID activityId,
            CreateActivityCommand command
    ) {

        Account creator = creationService.lockAuthorizedCreator(
                authenticatedEmail
        );

        Activity activity = activityRepository
                .findOwnedActivityForUpdate(
                        activityId,
                        creator.getId()
                )
                .orElseThrow(ActivityNotFoundException::new);

        Instant now = clock.instant();

        if (activity.getStatus() != ActivityStatus.PUBLISHED
                || !activity.getStartsAt().toInstant().isAfter(now)) {

            throw new ActivityNotEditableException();
        }

        ActivityCreationService.ValidatedActivity validated =
                creationService.validateForManagement(command);

        long confirmed = enrollmentRepository
                .countByActivity_IdAndStatus(
                        activityId,
                        ActivityEnrollmentStatus.CONFIRMED
                );

        if (validated.capacity() < confirmed) {

            throw new CapacityBelowConfirmedException();
        }

        boolean startChanged = !activity.getStartsAt()
                .toInstant()
                .equals(validated.startsAt().toInstant());

        ActivityCoordinates coordinates = validated.coordinates();

        activity.updateDetails(
                validated.title(),
                validated.category(),
                validated.description(),
                validated.startsAt(),
                validated.durationMinutes(),
                validated.capacity(),
                validated.location(),
                validated.commune(),
                coordinates,
                validated.accessibilityOptions()
        );

        if (startChanged) {

            organizationPostService.refreshExpirationForActivity(
                    activityId
            );
        }

        return toView(
                creator,
                activity,
                confirmed,
                now
        );
    }

    @Transactional
    public ActivityManagementView cancelOwnActivity(
            String authenticatedEmail,
            UUID activityId
    ) {

        Account creator = creationService.lockAuthorizedCreator(
                authenticatedEmail
        );

        Activity activity = activityRepository
                .findOwnedActivityForUpdate(
                        activityId,
                        creator.getId()
                )
                .orElseThrow(ActivityNotFoundException::new);

        long confirmed = enrollmentRepository
                .countByActivity_IdAndStatus(
                        activityId,
                        ActivityEnrollmentStatus.CONFIRMED
                );

        Instant now = clock.instant();

        if (activity.getStatus() == ActivityStatus.CANCELLED) {

            return toView(
                    creator,
                    activity,
                    0,
                    now
            );
        }

        if (activity.getStatus() != ActivityStatus.PUBLISHED) {

            throw new ActivityNotEditableException();
        }

        Instant inclusiveDeadline = activity
                .getStartsAt()
                .toInstant()
                .minus(CANCELLATION_CUTOFF);

        if (now.isAfter(inclusiveDeadline)) {

            throw new CancellationClosedException();
        }

        OffsetDateTime occurredAt = OffsetDateTime.ofInstant(
                now,
                ZoneOffset.UTC
        );

        List<ActivityCancellationNotice> notices =
                enrollmentRepository
                        .findConfirmedCancellationRecipients(
                                List.of(activityId)
                        )
                        .stream()
                        .map(row -> new ActivityCancellationNotice(
                                activityId,
                                row.getPersonId(),
                                row.getEmail(),
                                row.getActivityTitle(),
                                occurredAt
                        ))
                        .toList();

        if (!activity.cancelByCreator()) {

            return toView(
                    creator,
                    activity,
                    confirmed,
                    now
            );
        }

        if (!notices.isEmpty()) {

            noticeRepository.saveAllAndFlush(notices);
        }

        enrollmentRepository.cancelConfirmedForActivity(
                activityId,
                occurredAt
        );

        return toView(
                creator,
                activity,
                0,
                now
        );
    }

    @Transactional(readOnly = true)
    public List<ActivityParticipantView> getOrganizationParticipants(
            String authenticatedEmail,
            UUID activityId
    ) {

        Account creator = creationService.getAuthorizedCreator(
                authenticatedEmail
        );

        if (creator.getAccountType() != AccountType.ORGANIZATION) {

            throw new ParticipantRosterUnavailableException();
        }

        Activity activity = activityRepository
                .findByIdAndCreator_Id(
                        activityId,
                        creator.getId()
                )
                .orElseThrow(ActivityNotFoundException::new);

        return toParticipantViews(
                enrollmentRepository.findParticipantsForActivity(
                        activity.getId()
                )
        );
    }

    @Transactional(readOnly = true)
    public List<ActivityParticipantView> getActivityParticipants(
            String authenticatedEmail,
            UUID activityId
    ) {

        Account viewer = creationService.getAuthorizedCreator(
                authenticatedEmail
        );

        Activity activity = activityRepository
                .findById(activityId)
                .orElseThrow(ActivityNotFoundException::new);

        if (activity.getCreator().getId().equals(viewer.getId())) {

            return toParticipantViews(
                    visibleToViewer(enrollmentRepository.findParticipantsForActivity(activityId), viewer.getId())
            );
        }

        boolean isConfirmedParticipant =
                viewer.getAccountType() == AccountType.PERSON
                        && enrollmentRepository
                        .findByPerson_IdAndActivity_Id(
                                viewer.getId(),
                                activityId
                        )
                        .map(enrollment ->
                                enrollment.getStatus()
                                        == ActivityEnrollmentStatus.CONFIRMED
                        )
                        .orElse(false);

        if (!isConfirmedParticipant) {

            throw new ParticipantRosterUnavailableException();
        }

        return toParticipantViews(
                visibleToViewer(enrollmentRepository.findConfirmedParticipantsForActivity(activityId), viewer.getId())
        );
    }

    /** Cancels a published activity for an administrator-confirmed violation and records its notice outbox. */
    @Transactional
    public int cancelForConfirmedViolation(UUID activityId) {
        Activity activity = activityRepository.findByIdForUpdate(activityId)
                .orElseThrow(ActivityNotFoundException::new);
        if (activity.getStatus() != ActivityStatus.PUBLISHED) return 0;
        OffsetDateTime occurredAt = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        List<ActivityCancellationNotice> notices = enrollmentRepository
                .findConfirmedCancellationRecipients(List.of(activityId)).stream()
                .map(row -> new ActivityCancellationNotice(activityId, row.getPersonId(), row.getEmail(),
                        row.getActivityTitle(), occurredAt))
                .toList();
        if (!activity.cancelByCreator()) return 0;
        if (!notices.isEmpty()) noticeRepository.saveAllAndFlush(notices);
        enrollmentRepository.cancelConfirmedForActivity(activityId, occurredAt);
        return notices.size();
    }

    private List<ActivityParticipantProjection> visibleToViewer(
            List<ActivityParticipantProjection> rows, UUID viewerId) {
        if (rows.isEmpty()) return rows;
        List<UUID> participantIds = rows.stream().map(ActivityParticipantProjection::getPersonId)
                .filter(id -> !id.equals(viewerId)).distinct().toList();
        if (participantIds.isEmpty()) return rows;
        java.util.Set<UUID> participantsWhoBlockedViewer = java.util.Set.copyOf(
                accountBlockRepository.findActiveBlockerIdsAmong(participantIds, viewerId));
        if (participantsWhoBlockedViewer.isEmpty()) return rows;
        return rows.stream().filter(row -> !participantsWhoBlockedViewer.contains(row.getPersonId())).toList();
    }

    private static List<ActivityParticipantView> toParticipantViews(
            List<ActivityParticipantProjection> rows
    ) {

        Map<UUID, ParticipantAccumulator> participants =
                new LinkedHashMap<>();

        for (ActivityParticipantProjection row : rows) {

            ParticipantAccumulator participant =
                    participants.computeIfAbsent(
                            row.getPersonId(),
                            ignored -> new ParticipantAccumulator(
                                    row.getDisplayName(),
                                    row.getStatus(),
                                    row.isShowPhotoInActivity(),
                                    row.isShowInterestsInActivity()
                            )
                    );

            if (participant.showInterests
                    && row.getInterest() != null) {

                participant.interests.add(row.getInterest());
            }
        }

        return participants.values()
                .stream()
                .map(participant ->
                        new ActivityParticipantView(
                                participant.displayName,
                                participant.status,
                                participant.showPhoto,
                                participant.showInterests
                                        ? List.copyOf(participant.interests)
                                        : null
                        )
                )
                .toList();
    }

    private static final class ParticipantAccumulator {

        private final String displayName;
        private final ActivityEnrollmentStatus status;
        private final boolean showPhoto;
        private final boolean showInterests;

        private final LinkedHashSet<String> interests =
                new LinkedHashSet<>();

        private ParticipantAccumulator(
                String displayName,
                ActivityEnrollmentStatus status,
                boolean showPhoto,
                boolean showInterests
        ) {

            this.displayName = displayName;
            this.status = status;
            this.showPhoto = showPhoto;
            this.showInterests = showInterests;
        }
    }

    private Map<UUID, Long> confirmedCounts(
            Collection<Activity> activities
    ) {

        List<UUID> activityIds = activities.stream()
                .map(Activity::getId)
                .toList();

        return enrollmentRepository
                .countOccupiedByActivityIds(
                        activityIds,
                        ActivityEnrollmentStatus.CONFIRMED
                )
                .stream()
                .collect(Collectors.toMap(
                        row -> row.getActivityId(),
                        row -> row.getOccupiedSlots()
                ));
    }

    private static ActivityManagementView toView(
            Account creator,
            Activity activity,
            long confirmed,
            Instant now
    ) {

        int occupied = Math.toIntExact(confirmed);

        boolean reminderDot = ActivityReminderPolicy
                .shouldShowCreatorReminder(
                        creator,
                        activity,
                        now
                );

        return new ActivityManagementView(
                activity.getId(),
                activity.getTitle(),
                activity.getCategory(),
                activity.getDescription(),
                activity.getStartsAt(),
                activity.getDurationMinutes(),
                activity.getCapacity(),
                occupied,
                Math.max(
                        0,
                        activity.getCapacity() - occupied
                ),
                activity.getLocation(),
                activity.getCommune(),
                activity.getLocationLatitude(),
                activity.getLocationLongitude(),
                activity.getAccessibilityOptions(),
                activity.getStatus(),
                reminderDot
        );
    }
}
