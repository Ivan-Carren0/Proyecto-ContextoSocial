package cl.entrenos.activity.persistence;

import cl.entrenos.activity.domain.ActivityCancellationNotice;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActivityCancellationNoticeRepository extends JpaRepository<ActivityCancellationNotice, UUID> {
    long countByActivityId(UUID activityId);

    List<ActivityCancellationNotice> findByActivityIdOrderByPersonAccountId(UUID activityId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select notice
            from ActivityCancellationNotice notice
            where (notice.status = cl.entrenos.activity.domain.ActivityCancellationNoticeStatus.PENDING
                   and notice.availableAt <= :now)
               or (notice.status = cl.entrenos.activity.domain.ActivityCancellationNoticeStatus.SENDING
                   and notice.leaseUntil <= :now)
            order by notice.availableAt asc, notice.createdAt asc, notice.id asc
            """)
    List<ActivityCancellationNotice> findDueForUpdate(@Param("now") OffsetDateTime now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select notice from ActivityCancellationNotice notice where notice.id = :id")
    Optional<ActivityCancellationNotice> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select notice
            from ActivityCancellationNotice notice
            where notice.status = cl.entrenos.activity.domain.ActivityCancellationNoticeStatus.SENT
              and notice.sentAt < :cutoff
              and notice.recipientEmail is not null
            order by notice.sentAt asc, notice.id asc
            """)
    List<ActivityCancellationNotice> findSentBeforeForUpdate(
            @Param("cutoff") OffsetDateTime cutoff, Pageable pageable);
}
