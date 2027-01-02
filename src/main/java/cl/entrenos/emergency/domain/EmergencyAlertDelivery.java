package cl.entrenos.emergency.domain;

import cl.entrenos.account.domain.Account;
import cl.entrenos.trust.domain.TrustRelationship;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "emergency_alert_delivery")
public class EmergencyAlertDelivery {
    private static final int MAX_ATTEMPTS = 8;
    private static final Duration LEASE = Duration.ofMinutes(5);

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "alert_id", nullable = false)
    private EmergencyAlert alert;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "relationship_id", nullable = false)
    private TrustRelationship relationship;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_account_id", nullable = false)
    private Account recipient;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private EmergencyAlertDeliveryStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "available_at", nullable = false)
    private OffsetDateTime availableAt;

    @Column(name = "last_attempt_at")
    private OffsetDateTime lastAttemptAt;

    @Column(name = "lease_until")
    private OffsetDateTime leaseUntil;

    @Column(name = "lease_token")
    private UUID leaseToken;

    @Column(name = "sent_at")
    private OffsetDateTime sentAt;

    @Column(name = "last_error_code", length = 40)
    private String lastErrorCode;

    @Version
    @Column(nullable = false)
    private long version;

    protected EmergencyAlertDelivery() {
    }

    public EmergencyAlertDelivery(EmergencyAlert alert, TrustRelationship relationship,
                                  Account recipient, OffsetDateTime createdAt) {
        this.id = UUID.randomUUID();
        this.alert = Objects.requireNonNull(alert);
        this.relationship = Objects.requireNonNull(relationship);
        this.recipient = Objects.requireNonNull(recipient);
        this.status = EmergencyAlertDeliveryStatus.PENDING;
        this.availableAt = Objects.requireNonNull(createdAt);
    }

    public boolean claim(UUID token, OffsetDateTime now) {
        boolean due = status == EmergencyAlertDeliveryStatus.PENDING && !availableAt.isAfter(now);
        boolean expiredLease = status == EmergencyAlertDeliveryStatus.SENDING
                && leaseUntil != null && !leaseUntil.isAfter(now);
        if (!due && !expiredLease) return false;
        if (attemptCount >= MAX_ATTEMPTS) {
            status = EmergencyAlertDeliveryStatus.FAILED;
            clearLease();
            lastErrorCode = "RETRY_LIMIT_REACHED";
            return false;
        }
        status = EmergencyAlertDeliveryStatus.SENDING;
        attemptCount++;
        lastAttemptAt = now;
        leaseToken = Objects.requireNonNull(token);
        leaseUntil = now.plus(LEASE);
        return true;
    }

    public boolean markSent(UUID token, OffsetDateTime now) {
        if (!isCurrentClaim(token)) return false;
        status = EmergencyAlertDeliveryStatus.SENT;
        sentAt = now;
        lastErrorCode = null;
        clearLease();
        return true;
    }

    public boolean scheduleRetry(UUID token, OffsetDateTime now) {
        if (!isCurrentClaim(token)) return false;
        clearLease();
        lastErrorCode = "MAIL_SEND_FAILED";
        if (attemptCount >= MAX_ATTEMPTS) {
            status = EmergencyAlertDeliveryStatus.FAILED;
        } else {
            status = EmergencyAlertDeliveryStatus.PENDING;
            int exponent = Math.min(Math.max(attemptCount - 1, 0), 5);
            availableAt = now.plusMinutes(Math.min(1L << exponent, 60));
        }
        return true;
    }

    public boolean cancelIfNotClaimed() {
        if (status != EmergencyAlertDeliveryStatus.PENDING) return false;
        status = EmergencyAlertDeliveryStatus.CANCELLED;
        return true;
    }

    public boolean cancelExpiredClaim(OffsetDateTime now) {
        if (status != EmergencyAlertDeliveryStatus.SENDING || leaseUntil == null || leaseUntil.isAfter(now)) {
            return false;
        }
        status = EmergencyAlertDeliveryStatus.CANCELLED;
        clearLease();
        return true;
    }

    private boolean isCurrentClaim(UUID token) {
        return status == EmergencyAlertDeliveryStatus.SENDING && Objects.equals(leaseToken, token);
    }

    private void clearLease() {
        leaseToken = null;
        leaseUntil = null;
    }

    public UUID getId() { return id; }
    public EmergencyAlert getAlert() { return alert; }
    public TrustRelationship getRelationship() { return relationship; }
    public Account getRecipient() { return recipient; }
    public EmergencyAlertDeliveryStatus getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public OffsetDateTime getAvailableAt() { return availableAt; }
    public OffsetDateTime getLastAttemptAt() { return lastAttemptAt; }
    public OffsetDateTime getLeaseUntil() { return leaseUntil; }
    public UUID getLeaseToken() { return leaseToken; }
    public OffsetDateTime getSentAt() { return sentAt; }
    public String getLastErrorCode() { return lastErrorCode; }

    @Override
    public String toString() {
        return "EmergencyAlertDelivery[id=" + id + ", status=" + status + ", privateFields=redacted]";
    }
}
