package cl.entrenos.trust.domain;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** Canonical block state shared with the safety workflows planned for RF-23. */
@Entity
@Table(
        name = "account_block",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_account_block_pair",
                columnNames = {"blocker_account_id", "blocked_account_id"}),
        indexes = @Index(name = "idx_account_block_blocker_active", columnList = "blocker_account_id,active"))
public class AccountBlock {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "blocker_account_id", nullable = false)
    private Account blocker;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "blocked_account_id", nullable = false)
    private Account blocked;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "unblocked_at")
    private OffsetDateTime unblockedAt;

    protected AccountBlock() {
    }

    private AccountBlock(Account blocker, Account blocked, OffsetDateTime now) {
        if (blocker == null || blocked == null || blocker.getId().equals(blocked.getId())) {
            throw new IllegalArgumentException("Un bloqueo requiere dos cuentas distintas.");
        }
        if (blocker.getAccountType() != AccountType.PERSON || blocked.getAccountType() != AccountType.PERSON) {
            throw new IllegalArgumentException("Los bloqueos entre personas requieren cuentas personales.");
        }
        this.id = UUID.randomUUID();
        this.blocker = blocker;
        this.blocked = blocked;
        this.active = true;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    public static AccountBlock block(Account blocker, Account blocked, OffsetDateTime now) {
        return new AccountBlock(blocker, blocked, now);
    }

    public void unblock(OffsetDateTime now) {
        if (active) {
            active = false;
            unblockedAt = Objects.requireNonNull(now, "now");
            updatedAt = now;
        }
    }

    public void reactivate(OffsetDateTime now) {
        active = true;
        unblockedAt = null;
        updatedAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() { return id; }
    public Account getBlocker() { return blocker; }
    public Account getBlocked() { return blocked; }
    public boolean isActive() { return active; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public OffsetDateTime getUnblockedAt() { return unblockedAt; }
}
