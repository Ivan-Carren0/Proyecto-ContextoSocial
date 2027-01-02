package cl.entrenos.emergency.domain;

import cl.entrenos.account.domain.Account;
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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "emergency_alert")
public class EmergencyAlert {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_account_id", nullable = false)
    private Account owner;

    @Column(name = "idempotency_key", nullable = false, length = 36)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private EmergencyAlertStatus state;

    @Column(name = "started_at", nullable = false)
    private OffsetDateTime startedAt;

    @Column(name = "escalation_ready_at", nullable = false)
    private OffsetDateTime escalationReadyAt;

    @Column(name = "response_at")
    private OffsetDateTime responseAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "responder_account_id")
    private Account responder;

    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    @Column(name = "call_actions_available_at")
    private OffsetDateTime callActionsAvailableAt;

    @Column(name = "approximate_latitude", precision = 6, scale = 4)
    private BigDecimal approximateLatitude;

    @Column(name = "approximate_longitude", precision = 7, scale = 4)
    private BigDecimal approximateLongitude;

    @Version
    @Column(nullable = false)
    private long version;

    protected EmergencyAlert() {
    }

    public EmergencyAlert(Account owner, String idempotencyKey, OffsetDateTime startedAt,
                          BigDecimal latitude, BigDecimal longitude, boolean hasRecipients) {
        this.id = UUID.randomUUID();
        this.owner = Objects.requireNonNull(owner);
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey);
        this.startedAt = Objects.requireNonNull(startedAt);
        this.escalationReadyAt = startedAt.plusMinutes(10);
        this.state = hasRecipients ? EmergencyAlertStatus.CREATED : EmergencyAlertStatus.NO_RESPONSE;
        this.callActionsAvailableAt = hasRecipients ? null : startedAt;
        this.approximateLatitude = latitude;
        this.approximateLongitude = longitude;
    }

    public boolean reconcileDeadline(OffsetDateTime now) {
        if ((state == EmergencyAlertStatus.CREATED || state == EmergencyAlertStatus.SENT)
                && !now.isBefore(escalationReadyAt)) {
            state = EmergencyAlertStatus.NO_RESPONSE;
            callActionsAvailableAt = escalationReadyAt;
            clearLocation();
            return true;
        }
        return false;
    }

    public boolean makeCallsAvailableImmediately(OffsetDateTime now) {
        if (state == EmergencyAlertStatus.CREATED || state == EmergencyAlertStatus.SENT) {
            state = EmergencyAlertStatus.NO_RESPONSE;
            callActionsAvailableAt = Objects.requireNonNull(now);
            clearLocation();
            return true;
        }
        return false;
    }

    public boolean markNoticeSent() {
        if (state == EmergencyAlertStatus.CREATED) {
            state = EmergencyAlertStatus.SENT;
            return true;
        }
        return false;
    }

    public boolean respond(Account person, OffsetDateTime now) {
        if (state == EmergencyAlertStatus.RESPONDED) {
            return responder != null && responder.getId().equals(person.getId());
        }
        if (state == EmergencyAlertStatus.CANCELLED) {
            return false;
        }
        state = EmergencyAlertStatus.RESPONDED;
        responseAt = Objects.requireNonNull(now);
        responder = Objects.requireNonNull(person);
        clearLocation();
        return true;
    }

    public boolean cancel(OffsetDateTime now) {
        if (state == EmergencyAlertStatus.CANCELLED) {
            return false;
        }
        if (state == EmergencyAlertStatus.RESPONDED) {
            return false;
        }
        state = EmergencyAlertStatus.CANCELLED;
        cancelledAt = Objects.requireNonNull(now);
        callActionsAvailableAt = null;
        clearLocation();
        return true;
    }

    private void clearLocation() {
        approximateLatitude = null;
        approximateLongitude = null;
    }

    public UUID getId() { return id; }
    public Account getOwner() { return owner; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public EmergencyAlertStatus getState() { return state; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public OffsetDateTime getEscalationReadyAt() { return escalationReadyAt; }
    public OffsetDateTime getResponseAt() { return responseAt; }
    public Account getResponder() { return responder; }
    public OffsetDateTime getCancelledAt() { return cancelledAt; }
    public OffsetDateTime getCallActionsAvailableAt() { return callActionsAvailableAt; }
    public BigDecimal getApproximateLatitude() { return approximateLatitude; }
    public BigDecimal getApproximateLongitude() { return approximateLongitude; }

    @Override
    public String toString() {
        return "EmergencyAlert[id=" + id + ", state=" + state + ", privateFields=redacted]";
    }
}
