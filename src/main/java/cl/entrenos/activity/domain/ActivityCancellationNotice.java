package cl.entrenos.activity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "activity_cancellation_notice", uniqueConstraints = @UniqueConstraint(
        name = "uq_activity_cancellation_notice_activity_person",
        columnNames = {"activity_id", "person_account_id"}))
public class ActivityCancellationNotice {
    private static final Duration BASE_RETRY_DELAY = Duration.ofMinutes(1);
    private static final Duration MAX_RETRY_DELAY = Duration.ofHours(6);

    @Id
    private UUID id;

    @Column(name = "activity_id", nullable = false)
    private UUID activityId;

    @Column(name = "person_account_id", nullable = false)
    private UUID personAccountId;

    @Column(name = "recipient_email", length = 254)
    private String recipientEmail;

    @Column(name = "activity_title", length = 120)
    private String activityTitle;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ActivityCancellationNoticeStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "available_at", nullable = false)
    private OffsetDateTime availableAt;

    @Column(name = "lease_until")
    private OffsetDateTime leaseUntil;

    @Column(name = "lease_token")
    private UUID leaseToken;

    @Column(name = "last_attempt_at")
    private OffsetDateTime lastAttemptAt;

    @Column(name = "sent_at")
    private OffsetDateTime sentAt;

    @Column(name = "last_error_code", length = 64)
    private String lastErrorCode;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected ActivityCancellationNotice() {
    }

    public ActivityCancellationNotice(UUID activityId, UUID personAccountId, String recipientEmail,
                                      String activityTitle, OffsetDateTime createdAt) {
        this.id = UUID.randomUUID();
        this.activityId = Objects.requireNonNull(activityId);
        this.personAccountId = Objects.requireNonNull(personAccountId);
        this.recipientEmail = Objects.requireNonNull(recipientEmail);
        this.activityTitle = Objects.requireNonNull(activityTitle);
        this.status = ActivityCancellationNoticeStatus.PENDING;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.availableAt = createdAt;
    }

    public void claim(UUID token, OffsetDateTime now, OffsetDateTime leaseExpiration) {
        status = ActivityCancellationNoticeStatus.SENDING;
        attemptCount++;
        lastAttemptAt = now;
        leaseToken = Objects.requireNonNull(token);
        leaseUntil = Objects.requireNonNull(leaseExpiration);
    }

    public boolean markSent(UUID token, OffsetDateTime now) {
        if (!isCurrentClaim(token)) {
            return false;
        }
        status = ActivityCancellationNoticeStatus.SENT;
        sentAt = now;
        leaseToken = null;
        leaseUntil = null;
        lastErrorCode = null;
        return true;
    }

    public boolean scheduleRetry(UUID token, OffsetDateTime now) {
        if (!isCurrentClaim(token)) {
            return false;
        }
        status = ActivityCancellationNoticeStatus.PENDING;
        availableAt = now.plus(retryDelay());
        leaseToken = null;
        leaseUntil = null;
        lastErrorCode = "MAIL_SEND_FAILED";
        return true;
    }

    public void redactSentSnapshot() {
        if (status != ActivityCancellationNoticeStatus.SENT) {
            throw new IllegalStateException("Solo se pueden anonimizar avisos enviados.");
        }
        recipientEmail = null;
        activityTitle = null;
    }

    private boolean isCurrentClaim(UUID token) {
        return status == ActivityCancellationNoticeStatus.SENDING && Objects.equals(leaseToken, token);
    }

    private Duration retryDelay() {
        int exponent = Math.min(Math.max(attemptCount - 1, 0), 15);
        long minutes = Math.min(BASE_RETRY_DELAY.toMinutes() * (1L << exponent), MAX_RETRY_DELAY.toMinutes());
        return Duration.ofMinutes(minutes);
    }

    public UUID getId() { return id; }
    public UUID getActivityId() { return activityId; }
    public UUID getPersonAccountId() { return personAccountId; }
    public String getRecipientEmail() { return recipientEmail; }
    public String getActivityTitle() { return activityTitle; }
    public ActivityCancellationNoticeStatus getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public OffsetDateTime getAvailableAt() { return availableAt; }
    public OffsetDateTime getLeaseUntil() { return leaseUntil; }
    public UUID getLeaseToken() { return leaseToken; }
    public OffsetDateTime getLastAttemptAt() { return lastAttemptAt; }
    public OffsetDateTime getSentAt() { return sentAt; }
    public String getLastErrorCode() { return lastErrorCode; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
}
