package cl.entrenos.messaging.service;

import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.trust.domain.FriendshipState;
import cl.entrenos.trust.persistence.AccountBlockRepository;
import cl.entrenos.trust.persistence.FriendshipRepository;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ConversationAccessPolicy {

    private final FriendshipRepository friendshipRepository;
    private final AccountBlockRepository accountBlockRepository;
    private final ActivityEnrollmentRepository enrollmentRepository;
    private final ActivityRepository activityRepository;

    public ConversationAccessPolicy(
            FriendshipRepository friendshipRepository,
            AccountBlockRepository accountBlockRepository,
            ActivityEnrollmentRepository enrollmentRepository,
            ActivityRepository activityRepository) {
        this.friendshipRepository = friendshipRepository;
        this.accountBlockRepository = accountBlockRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.activityRepository = activityRepository;
    }

    public boolean hasActiveBlock(UUID firstPersonId, UUID secondPersonId) {
        return accountBlockRepository.existsByBlocker_IdAndBlocked_IdAndActiveTrue(
                        firstPersonId, secondPersonId)
                || accountBlockRepository.existsByBlocker_IdAndBlocked_IdAndActiveTrue(
                        secondPersonId, firstPersonId);
    }

    public boolean canSend(UUID firstPersonId, UUID secondPersonId, OffsetDateTime now, boolean lockActivities) {
        if (hasActiveBlock(firstPersonId, secondPersonId)) {
            return false;
        }

        UUID lowerId = firstPersonId.compareTo(secondPersonId) < 0 ? firstPersonId : secondPersonId;
        UUID higherId = lowerId.equals(firstPersonId) ? secondPersonId : firstPersonId;

        if (friendshipRepository.existsByPersonOne_IdAndPersonTwo_IdAndState(
                lowerId, higherId, FriendshipState.ACTIVE)) {
            return true;
        }

        List<ActivityEnrollment> candidates = enrollmentRepository.findConfirmedMessagingActivitiesForPeople(
                firstPersonId, secondPersonId);
        if (candidates.isEmpty()) {
            return false;
        }

        if (lockActivities) {
            candidates.stream()
                    .map(enrollment -> enrollment.getActivity().getId())
                    .distinct()
                    .sorted(Comparator.naturalOrder())
                    .forEach(activityId -> activityRepository.findByIdForUpdate(activityId));
            candidates = enrollmentRepository.findConfirmedMessagingActivitiesForPeople(firstPersonId, secondPersonId);
        }

        Map<UUID, PairEnrollment> byActivity = new HashMap<>();
        for (ActivityEnrollment enrollment : candidates) {
            UUID activityId = enrollment.getActivity().getId();
            PairEnrollment pair = byActivity.computeIfAbsent(activityId, ignored -> new PairEnrollment());
            if (enrollment.getPerson().getId().equals(firstPersonId)) {
                pair.first = enrollment;
            } else if (enrollment.getPerson().getId().equals(secondPersonId)) {
                pair.second = enrollment;
            }
        }

        return byActivity.values().stream().anyMatch(pair -> isWithinActivityWindow(pair, now));
    }

    private static boolean isWithinActivityWindow(PairEnrollment pair, OffsetDateTime now) {
        if (pair.first == null || pair.second == null) {
            return false;
        }
        Activity activity = pair.first.getActivity();
        if (activity.getStatus() == ActivityStatus.CANCELLED) {
            return false;
        }
        if (now.isBefore(activity.getCreatedAt())
                || now.isBefore(pair.first.getRegisteredAt())
                || now.isBefore(pair.second.getRegisteredAt())) {
            return false;
        }

        OffsetDateTime endsAt = activity.getStartsAt().plusMinutes(activity.getDurationMinutes());
        return now.isBefore(endsAt.plusHours(24));
    }

    private static final class PairEnrollment {
        private ActivityEnrollment first;
        private ActivityEnrollment second;
    }
}
