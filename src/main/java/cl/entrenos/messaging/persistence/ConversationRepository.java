package cl.entrenos.messaging.persistence;

import cl.entrenos.messaging.domain.Conversation;
import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

    Optional<Conversation> findByPersonOne_IdAndPersonTwo_Id(UUID personOneId, UUID personTwoId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select conversation from Conversation conversation where conversation.id = :id")
    Optional<Conversation> findByIdForUpdate(@Param("id") UUID id);

    @Query("""
            select conversation.id as conversationId,
                   case when personOne.id = :personId then personTwo.id else personOne.id end as otherAccountId,
                   case when personOne.id = :personId
                        then personTwo.personProfile.displayName
                        else personOne.personProfile.displayName end as otherDisplayName,
                   max(message.sentAt) as latestMessageAt
            from Conversation conversation
            join conversation.personOne personOne
            join conversation.personTwo personTwo
            join ConversationMessage message on message.conversation.id = conversation.id
            where (personOne.id = :personId or personTwo.id = :personId)
              and message.expiresAt > :now
            group by conversation.id,
                     personOne.id,
                     personTwo.id,
                     personOne.personProfile.displayName,
                     personTwo.personProfile.displayName
            order by max(message.sentAt) desc, conversation.id desc
            """)
    List<ConversationSummaryProjection> findRecentWithCurrentMessages(
            @Param("personId") UUID personId,
            @Param("now") OffsetDateTime now,
            Pageable pageable);
}
