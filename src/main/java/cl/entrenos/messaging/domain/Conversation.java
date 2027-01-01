package cl.entrenos.messaging.domain;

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

@Entity
@Table(
        name = "conversation",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_conversation_participants",
                columnNames = {"person_one_account_id", "person_two_account_id"}),
        indexes = {
                @Index(name = "ix_conversation_person_one", columnList = "person_one_account_id"),
                @Index(name = "ix_conversation_person_two", columnList = "person_two_account_id")
        })
public class Conversation {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_one_account_id", nullable = false)
    private Account personOne;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_two_account_id", nullable = false)
    private Account personTwo;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected Conversation() {
    }

    private Conversation(Account first, Account second, OffsetDateTime createdAt) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        if (first.getId().equals(second.getId())) {
            throw new IllegalArgumentException("Una conversación requiere dos personas distintas.");
        }
        if (first.getAccountType() != AccountType.PERSON
                || second.getAccountType() != AccountType.PERSON) {
            throw new IllegalArgumentException("La mensajería solo admite cuentas personales.");
        }
        if (first.getId().compareTo(second.getId()) < 0) {
            personOne = first;
            personTwo = second;
        } else {
            personOne = second;
            personTwo = first;
        }
        id = UUID.randomUUID();
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public static Conversation direct(Account first, Account second, OffsetDateTime createdAt) {
        return new Conversation(first, second, createdAt);
    }

    public UUID getId() {
        return id;
    }

    public Account getPersonOne() {
        return personOne;
    }

    public Account getPersonTwo() {
        return personTwo;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public boolean includes(UUID accountId) {
        return accountId != null
                && (personOne.getId().equals(accountId) || personTwo.getId().equals(accountId));
    }

    public Account otherPerson(UUID accountId) {
        if (personOne.getId().equals(accountId)) {
            return personTwo;
        }
        if (personTwo.getId().equals(accountId)) {
            return personOne;
        }
        throw new IllegalArgumentException("La cuenta no participa en esta conversación.");
    }
}
