package cl.entrenos.moderation.domain;

import cl.entrenos.account.domain.Account;
import cl.entrenos.activity.domain.Activity;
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
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "moderation_report")
public class ModerationReport {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reporter_account_id", nullable = false)
    private Account reporter;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 16)
    private ModerationTargetType targetType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_account_id")
    private Account targetAccount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_activity_id")
    private Activity targetActivity;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason_code", nullable = false, length = 48)
    private ModerationReason reason;

    @Column(name = "other_description", columnDefinition = "text")
    private String otherDescription;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private ModerationReportStatus status;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by_admin_id")
    private Account reviewedBy;

    @Column(name = "reviewed_at")
    private OffsetDateTime reviewedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", length = 24)
    private ModerationDecision decision;

    @Column(name = "decision_reason", columnDefinition = "text")
    private String decisionReason;

    @Version
    @Column(nullable = false)
    private long version;

    protected ModerationReport() {
    }

    public ModerationReport(Account reporter, ModerationTargetType targetType,
                            Account targetAccount, Activity targetActivity,
                            ModerationReason reason, String otherDescription,
                            OffsetDateTime createdAt) {
        this.id = UUID.randomUUID();
        this.reporter = Objects.requireNonNull(reporter);
        this.targetType = Objects.requireNonNull(targetType);
        this.targetAccount = targetAccount;
        this.targetActivity = targetActivity;
        this.reason = Objects.requireNonNull(reason);
        this.otherDescription = otherDescription;
        this.status = ModerationReportStatus.PENDING;
        this.createdAt = Objects.requireNonNull(createdAt);
        if (targetType == ModerationTargetType.ACTIVITY && (targetActivity == null || targetAccount != null)
                || targetType != ModerationTargetType.ACTIVITY && (targetAccount == null || targetActivity != null)) {
            throw new IllegalArgumentException("El objeto denunciado no coincide con su tipo.");
        }
        if (reason == ModerationReason.OTROS && (otherDescription == null || otherDescription.isBlank())) {
            throw new IllegalArgumentException("Describe el motivo cuando seleccionas Otros.");
        }
    }

    public void resolve(Account admin, ModerationDecision decision, String reason, OffsetDateTime at) {
        if (status != ModerationReportStatus.PENDING) {
            throw new IllegalStateException("La denuncia ya fue resuelta.");
        }
        this.reviewedBy = Objects.requireNonNull(admin);
        this.decision = Objects.requireNonNull(decision);
        this.decisionReason = Objects.requireNonNull(reason);
        this.reviewedAt = Objects.requireNonNull(at);
        this.status = decision == ModerationDecision.CONFIRMED_VIOLATION
                ? ModerationReportStatus.CONFIRMED_VIOLATION
                : ModerationReportStatus.NO_VIOLATION;
    }

    public UUID getId() { return id; }
    public Account getReporter() { return reporter; }
    public ModerationTargetType getTargetType() { return targetType; }
    public Account getTargetAccount() { return targetAccount; }
    public Activity getTargetActivity() { return targetActivity; }
    public ModerationReason getReason() { return reason; }
    public String getOtherDescription() { return otherDescription; }
    public ModerationReportStatus getStatus() { return status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public Account getReviewedBy() { return reviewedBy; }
    public OffsetDateTime getReviewedAt() { return reviewedAt; }
    public ModerationDecision getDecision() { return decision; }
    public String getDecisionReason() { return decisionReason; }
}
