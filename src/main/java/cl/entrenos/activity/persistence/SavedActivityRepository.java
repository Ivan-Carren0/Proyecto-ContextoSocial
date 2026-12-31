package cl.entrenos.activity.persistence;

import cl.entrenos.activity.domain.SavedActivity;
import cl.entrenos.activity.domain.SavedActivityId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface SavedActivityRepository extends JpaRepository<SavedActivity, SavedActivityId> {

    @Query("""
            select saved
            from SavedActivity saved
            join fetch saved.activity
            where saved.id.personAccountId = :personAccountId
            order by saved.activity.startsAt asc
            """)
    List<SavedActivity> findAllForPerson(@Param("personAccountId") UUID personAccountId);
}
