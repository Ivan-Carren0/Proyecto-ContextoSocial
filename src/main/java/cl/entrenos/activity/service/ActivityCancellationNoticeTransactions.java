package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.ActivityCancellationNotice;
import cl.entrenos.activity.persistence.ActivityCancellationNoticeRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class ActivityCancellationNoticeTransactions {
    private final ActivityCancellationNoticeRepository noticeRepository;

    public ActivityCancellationNoticeTransactions(ActivityCancellationNoticeRepository noticeRepository) {
        this.noticeRepository = noticeRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<ClaimedNotice> claimDueBatch(OffsetDateTime now, int limit) {
        List<ActivityCancellationNotice> notices = noticeRepository.findDueForUpdate(now, PageRequest.of(0, limit));
        for (ActivityCancellationNotice notice : notices) {
            notice.claim(UUID.randomUUID(), now, now.plusMinutes(15));
        }
        noticeRepository.saveAllAndFlush(notices);
        return notices.stream().map(ClaimedNotice::from).toList();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markSent(UUID noticeId, UUID leaseToken, OffsetDateTime now) {
        noticeRepository.findByIdForUpdate(noticeId)
                .ifPresent(notice -> notice.markSent(leaseToken, now));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void scheduleRetry(UUID noticeId, UUID leaseToken, OffsetDateTime now) {
        noticeRepository.findByIdForUpdate(noticeId)
                .ifPresent(notice -> notice.scheduleRetry(leaseToken, now));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int redactSentSnapshotsBefore(OffsetDateTime cutoff, int limit) {
        List<ActivityCancellationNotice> notices = noticeRepository.findSentBeforeForUpdate(
                cutoff, PageRequest.of(0, limit));
        notices.forEach(ActivityCancellationNotice::redactSentSnapshot);
        noticeRepository.saveAllAndFlush(notices);
        return notices.size();
    }

    public record ClaimedNotice(UUID id, UUID leaseToken, String recipientEmail, String activityTitle) {
        private static ClaimedNotice from(ActivityCancellationNotice notice) {
            return new ClaimedNotice(notice.getId(), notice.getLeaseToken(),
                    notice.getRecipientEmail(), notice.getActivityTitle());
        }
    }
}
