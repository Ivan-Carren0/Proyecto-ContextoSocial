package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityCancellationNotice;
import cl.entrenos.activity.domain.ActivityCoordinates;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityCancellationNoticeRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.EnrollmentCancellationRecipientProjection;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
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

import static cl.entrenos.activity.service.ActivityManagementExceptions.ActivityNotEditableException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.ActivityNotFoundException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.CancellationClosedException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.CapacityBelowConfirmedException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.ParticipantRosterUnavailableException;

@Service
public class ActivityManagementService {
    private static final Duration CANCELLATION_CUTOFF = Duration.ofHours(24);

    private final ActivityCreationService creationService;
    private final ActivityRepository activityRepository;
    private final ActivityEnrollmentRepository enrollmentRepository;
    private final ActivityCancellationNoticeRepository noticeRepository;
    private final OrganizationPostService organizationPostService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public ActivityManagementService(
            ActivityCreationService creationService,
            ActivityRepository activityRepository,
            ActivityEnrollmentRepository enrollmentRepository,
            ActivityCancellationNoticeRepository noticeRepository,
            OrganizationPostService organizationPostService,
            ApplicationEventPublisher eventPublisher,
            Clock clock) {
        this.creationService = creationService;
        this.activityRepository = activityRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.noticeRepository = noticeRepository;
        this.organizationPostService = organizationPostService;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ActivityManagementView> getOwnActivities(String authenticatedEmail) {
        Account creator = creationService.getAuthorizedCreator(authenticatedEmail);
        List<Activity> activities = activityRepository.findByCreator_IdOrderByStartsAtAsc(creator.getId());
        if (activities.isEmpty()) {
            return List.of();
        }
        Map<UUID, Long> confirmedByActivity = confirmedCounts(activities);
        return activities.stream()
                .map(activity -> toView(activity, confirmedByActivity.getOrDefault(activity.getId(), 0L)))
                .toList();
    }

    @Transactional
    public ActivityManagementView updateOwnActivity(
            String authenticatedEmail, UUID activityId, CreateActivityCommand command) {
        Account creator = creationService.lockAuthorizedCreator(authenticatedEmail);
        Activity activity = activityRepository.findOwnedActivityForUpdate(activityId, creator.getId())
                .orElseThrow(ActivityNotFoundException::new);
        Instant now = clock.instant();
        if (activity.getStatus() != ActivityStatus.PUBLISHED
                || !activity.getStartsAt().toInstant().isAfter(now)) {
            throw new ActivityNotEditableException();
        }

        ActivityCreationService.ValidatedActivity validated = creationService.validateForManagement(command);
        long confirmed = enrollmentRepository.countByActivity_IdAndStatus(activityId, ActivityEnrollmentStatus.CONFIRMED);
        if (validated.capacity() < confirmed) {
            throw new CapacityBelowConfirmedException();
        }

        boolean startChanged = !activity.getStartsAt().toInstant().equals(validated.startsAt().toInstant());
        ActivityCoordinates coordinates = validated.coordinates();
        activity.updateDetails(validated.title(), validated.category(), validated.description(),
                validated.startsAt(), validated.durationMinutes(), validated.capacity(), validated.location(),
                validated.commune(), coordinates, validated.accessibilityOptions());
        if (startChanged) {
            organizationPostService.refreshExpirationForActivity(activityId);
        }
        return toView(activity, confirmed);
    }

    @Transactional
    public ActivityManagementView cancelOwnActivity(String authenticatedEmail, UUID activityId) {
        Account creator = creationService.lockAuthorizedCreator(authenticatedEmail);
        Activity activity = activityRepository.findOwnedActivityForUpdate(activityId, creator.getId())
                .orElseThrow(ActivityNotFoundException::new);
        long confirmed = enrollmentRepository.countByActivity_IdAndStatus(activityId, ActivityEnrollmentStatus.CONFIRMED);

        if (activity.getStatus() == ActivityStatus.CANCELLED) {
            return toView(activity, 0);
        }
        if (activity.getStatus() != ActivityStatus.PUBLISHED) {
            throw new ActivityNotEditableException();
        }

        Instant now = clock.instant();
        Instant inclusiveDeadline = activity.getStartsAt().toInstant().minus(CANCELLATION_CUTOFF);
        if (now.isAfter(inclusiveDeadline)) {
            throw new CancellationClosedException();
        }

        OffsetDateTime occurredAt = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        List<ActivityCancellationNotice> notices = enrollmentRepository
                .findConfirmedCancellationRecipients(List.of(activityId)).stream()
                .map(row -> new ActivityCancellationNotice(activityId, row.getPersonId(), row.getEmail(),
                        row.getActivityTitle(), occurredAt))
                .toList();

        if (!activity.cancelByCreator()) {
            return toView(activity, confirmed);
        }
        if (!notices.isEmpty()) {
            noticeRepository.saveAllAndFlush(notices);
        }
        enrollmentRepository.cancelConfirmedForActivity(
                activityId, occurredAt);
        if (!notices.isEmpty()) {
            eventPublisher.publishEvent(new CreatorActivityCancelledEvent(
                    activityId, occurredAt, notices.stream().map(ActivityCancellationNotice::getId).toList()));
        }
        return toView(activity, 0);
    }

    @Transactional(readOnly = true)
    public List<ActivityParticipantView> getOrganizationParticipants(String authenticatedEmail, UUID activityId) {
        Account creator = creationService.getAuthorizedCreator(authenticatedEmail);
        if (creator.getAccountType() != AccountType.ORGANIZATION) {
            throw new ParticipantRosterUnavailableException();
        }
        Activity activity = activityRepository.findByIdAndCreator_Id(activityId, creator.getId())
                .orElseThrow(ActivityNotFoundException::new);
        return enrollmentRepository.findParticipantsForActivity(activity.getId()).stream()
                .map(row -> new ActivityParticipantView(row.getDisplayName(), row.getStatus()))
                .toList();
    }

    private Map<UUID, Long> confirmedCounts(Collection<Activity> activities) {
        List<UUID> activityIds = activities.stream().map(Activity::getId).toList();
        return enrollmentRepository.countOccupiedByActivityIds(activityIds, ActivityEnrollmentStatus.CONFIRMED)
                .stream().collect(Collectors.toMap(row -> row.getActivityId(), row -> row.getOccupiedSlots()));
    }

    private static ActivityManagementView toView(Activity activity, long confirmed) {
        int occupied = Math.toIntExact(confirmed);
        return new ActivityManagementView(activity.getId(), activity.getTitle(), activity.getCategory(),
                activity.getDescription(), activity.getStartsAt(), activity.getDurationMinutes(),
                activity.getCapacity(), occupied, Math.max(0, activity.getCapacity() - occupied),
                activity.getLocation(), activity.getCommune(), activity.getLocationLatitude(),
                activity.getLocationLongitude(), activity.getAccessibilityOptions(), activity.getStatus());
    }
}
