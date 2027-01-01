package cl.entrenos.moderation.domain;

import cl.entrenos.account.domain.Account;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "moderation_person_sanction")
public class PersonSanction {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_report_id", nullable = false)
    private ModerationReport sourceReport;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "issued_by_admin_id", nullable = false)
    private Account issuedBy;

    @Column(name = "issued_at", nullable = false)
    private OffsetDateTime issuedAt;

    @Column(nullable = false)
    private boolean active;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lifted_by_admin_id")
    private Account liftedBy;

    @Column(name = "lifted_at")
    private OffsetDateTime liftedAt;

    @Column(name = "lift_reason", columnDefinition = "text")
    private String liftReason;

    protected PersonSanction() {
    }

    public PersonSanction(Account account, ModerationReport report, Account admin, OffsetDateTime issuedAt) {
        this.id = UUID.randomUUID();
        this.account = Objects.requireNonNull(account);
        this.sourceReport = Objects.requireNonNull(report);
        this.issuedBy = Objects.requireNonNull(admin);
        this.issuedAt = Objects.requireNonNull(issuedAt);
        this.active = true;
    }

    public void lift(Account admin, String reason, OffsetDateTime at) {
        if (!active) throw new IllegalStateException("La sanción ya está levantada.");
        active = false;
        liftedBy = Objects.requireNonNull(admin);
        liftReason = Objects.requireNonNull(reason);
        liftedAt = Objects.requireNonNull(at);
    }

    public UUID getId() { return id; }
    public Account getAccount() { return account; }
    public ModerationReport getSourceReport() { return sourceReport; }
    public Account getIssuedBy() { return issuedBy; }
    public OffsetDateTime getIssuedAt() { return issuedAt; }
    public boolean isActive() { return active; }
    public Account getLiftedBy() { return liftedBy; }
    public OffsetDateTime getLiftedAt() { return liftedAt; }
    public String getLiftReason() { return liftReason; }
}
