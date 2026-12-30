package cl.entrenos.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "admin_account_review")
public class AdminAccountReview {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "admin_id", nullable = false)
    private Account admin;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ReviewDecision decision;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(name = "reviewed_at", nullable = false)
    private OffsetDateTime reviewedAt;

    protected AdminAccountReview() {
    }

    public AdminAccountReview(Account account, Account admin, ReviewDecision decision,
                              String reason, OffsetDateTime reviewedAt) {
        this.id = UUID.randomUUID();
        this.account = account;
        this.admin = admin;
        this.decision = decision;
        this.reason = reason;
        this.reviewedAt = reviewedAt;
    }

    public UUID getId() {
        return id;
    }

    public Account getAccount() {
        return account;
    }

    public Account getAdmin() {
        return admin;
    }

    public ReviewDecision getDecision() {
        return decision;
    }

    public String getReason() {
        return reason;
    }

    public OffsetDateTime getReviewedAt() {
        return reviewedAt;
    }
}
