package cl.entrenos.moderation.persistence;

import cl.entrenos.moderation.domain.ModerationReport;
import cl.entrenos.moderation.domain.ModerationReportStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ModerationReportRepository extends JpaRepository<ModerationReport, UUID> {

    List<ModerationReport> findByStatusOrderByCreatedAtAscIdAsc(ModerationReportStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select report from ModerationReport report where report.id = :id")
    Optional<ModerationReport> findByIdForUpdate(@Param("id") UUID id);
}
