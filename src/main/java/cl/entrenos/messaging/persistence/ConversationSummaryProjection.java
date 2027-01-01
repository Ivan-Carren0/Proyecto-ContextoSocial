package cl.entrenos.messaging.persistence;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface ConversationSummaryProjection {
    UUID getConversationId();

    UUID getOtherAccountId();

    String getOtherDisplayName();

    OffsetDateTime getLatestMessageAt();
}
