package cl.entrenos.plan.persistence;

import cl.entrenos.plan.domain.GoalProgressEvent;
import cl.entrenos.plan.domain.GoalProgressEventType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface GoalProgressEventRepository
        extends JpaRepository<GoalProgressEvent, UUID> {

    boolean existsByPerson_IdAndEventTypeAndSourceId(
            UUID personId,
            GoalProgressEventType eventType,
            UUID sourceId
    );

    long countByPerson_IdAndEventType(
            UUID personId,
            GoalProgressEventType eventType
    );

    long countByPerson_Id(
            UUID personId
    );

    List<GoalProgressEvent> findAllByPerson_IdOrderByOccurredAtDesc(
            UUID personId
    );

    @Query("""
            SELECT event.sourceId
            FROM GoalProgressEvent event
            WHERE event.person.id = :personId
              AND event.eventType = :eventType
              AND event.sourceId IN :sourceIds
            """)
    List<UUID> findRegisteredSourceIds(
            @Param("personId") UUID personId,
            @Param("eventType") GoalProgressEventType eventType,
            @Param("sourceIds") Collection<UUID> sourceIds
    );

    @Query("""
            SELECT event.sourceId
            FROM GoalProgressEvent event
            WHERE event.person.id = :personId
              AND event.eventType = :eventType
            """)
    List<UUID> findSourceIdsByPersonAndType(
            @Param("personId") UUID personId,
            @Param("eventType") GoalProgressEventType eventType
    );
}