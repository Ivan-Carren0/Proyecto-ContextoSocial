package cl.entrenos.messaging.domain;

import cl.entrenos.account.domain.Account;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(
        name = "conversation_message",
        indexes = {
                @Index(name = "ix_conversation_message_order", columnList = "conversation_id,sent_at,id"),
                @Index(name = "ix_conversation_message_expiry", columnList = "expires_at"),
                @Index(name = "ix_conversation_message_sender_time", columnList = "sender_account_id,sent_at")
        })
public class ConversationMessage {

    public static final int RETENTION_DAYS = 14;

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private Conversation conversation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_account_id", nullable = false)
    private Account sender;

    @Column(name = "message_body", nullable = false, columnDefinition = "text")
    private String body;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private OffsetDateTime sentAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private OffsetDateTime expiresAt;

    protected ConversationMessage() {
    }

    private ConversationMessage(
            Conversation conversation,
            Account sender,
            String body,
            OffsetDateTime sentAt) {
        this.id = UUID.randomUUID();
        this.conversation = Objects.requireNonNull(conversation, "conversation");
        this.sender = Objects.requireNonNull(sender, "sender");
        if (!conversation.includes(sender.getId())) {
            throw new IllegalArgumentException("El emisor debe participar en la conversación.");
        }
        this.body = Objects.requireNonNull(body, "body");
        this.sentAt = Objects.requireNonNull(sentAt, "sentAt");
        this.expiresAt = sentAt.plusDays(RETENTION_DAYS);
    }

    public static ConversationMessage send(
            Conversation conversation,
            Account sender,
            String body,
            OffsetDateTime sentAt) {
        return new ConversationMessage(conversation, sender, body, sentAt);
    }

    public UUID getId() {
        return id;
    }

    public Conversation getConversation() {
        return conversation;
    }

    public Account getSender() {
        return sender;
    }

    public String getBody() {
        return body;
    }

    public OffsetDateTime getSentAt() {
        return sentAt;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    @Override
    public String toString() {
        return "ConversationMessage[id=" + id
                + ", conversationId=" + (conversation == null ? null : conversation.getId())
                + ", senderId=" + (sender == null ? null : sender.getId())
                + ", sentAt=" + sentAt
                + ", expiresAt=" + expiresAt
                + ", body=<redacted>]";
    }
}
