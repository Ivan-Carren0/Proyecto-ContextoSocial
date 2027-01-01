package cl.entrenos.messaging.persistence;

import cl.entrenos.messaging.domain.ConversationMessage;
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

public interface ConversationMessageRepository extends JpaRepository<ConversationMessage, UUID> {

    @Query("""
            select message
            from ConversationMessage message
            where message.conversation.id = :conversationId
              and message.expiresAt > :now
            order by message.sentAt desc, message.id desc
            """)
    List<ConversationMessage> findCurrentFirstPage(
            @Param("conversationId") UUID conversationId,
            @Param("now") OffsetDateTime now,
            Pageable pageable);

    @Query("""
            select message
            from ConversationMessage message
            where message.conversation.id = :conversationId
              and message.expiresAt > :now
              and (message.sentAt < :beforeSentAt
                   or (message.sentAt = :beforeSentAt and message.id < :beforeId))
            order by message.sentAt desc, message.id desc
            """)
    List<ConversationMessage> findCurrentAfterCursor(
            @Param("conversationId") UUID conversationId,
            @Param("now") OffsetDateTime now,
            @Param("beforeSentAt") OffsetDateTime beforeSentAt,
            @Param("beforeId") UUID beforeId,
            Pageable pageable);

    @Query("""
            select count(message)
            from ConversationMessage message
            where message.sender.id = :senderId
              and message.sentAt > :windowStart
            """)
    long countSentAfter(
            @Param("senderId") UUID senderId,
            @Param("windowStart") OffsetDateTime windowStart);

    @Query("""
            select min(message.sentAt)
            from ConversationMessage message
            where message.sender.id = :senderId
              and message.sentAt > :windowStart
            """)
    Optional<OffsetDateTime> findOldestSentAfter(
            @Param("senderId") UUID senderId,
            @Param("windowStart") OffsetDateTime windowStart);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select message
            from ConversationMessage message
            where message.expiresAt <= :now
            order by message.expiresAt asc, message.id asc
            """)
    List<ConversationMessage> findExpiredForCleanup(
            @Param("now") OffsetDateTime now,
            Pageable pageable);
}
