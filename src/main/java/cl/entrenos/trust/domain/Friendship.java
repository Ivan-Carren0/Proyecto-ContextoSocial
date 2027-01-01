package cl.entrenos.trust.domain;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** Canonical, reusable friendship request and state shared by RF-20 and RF-22. */
@Entity
@Table(
        name = "friendship",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_friendship_people",
                columnNames = {"person_one_account_id", "person_two_account_id"}),
        indexes = {
                @Index(name = "idx_friendship_person_one_state", columnList = "person_one_account_id,state"),
                @Index(name = "idx_friendship_person_two_state", columnList = "person_two_account_id,state")
        })
public class Friendship {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_one_account_id", nullable = false)
    private Account personOne;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_two_account_id", nullable = false)
    private Account personTwo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "requested_by_account_id", nullable = false)
    private Account requestedBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private FriendshipState state;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "accepted_at")
    private OffsetDateTime acceptedAt;

    @Column(name = "ended_at")
    private OffsetDateTime endedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected Friendship() {
    }

    private Friendship(Account requester, Account addressee, OffsetDateTime now) {
        requireDifferentPeople(requester, addressee);
        requirePerson(requester);
        requirePerson(addressee);
        this.id = UUID.randomUUID();
        if (requester.getId().compareTo(addressee.getId()) < 0) {
            this.personOne = requester;
            this.personTwo = addressee;
        } else {
            this.personOne = addressee;
            this.personTwo = requester;
        }
        this.requestedBy = requester;
        this.state = FriendshipState.PENDING;
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public static Friendship request(Account requester, Account addressee, OffsetDateTime now) {
        return new Friendship(requester, addressee, now);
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

    public Account getRequestedBy() {
        return requestedBy;
    }

    public FriendshipState getState() {
        return state;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getAcceptedAt() {
        return acceptedAt;
    }

    public OffsetDateTime getEndedAt() {
        return endedAt;
    }

    public void accept(Account acceptingPerson, OffsetDateTime now) {
        requirePending();
        requireParticipant(acceptingPerson);
        if (acceptingPerson.getId().equals(requestedBy.getId())) {
            throw new IllegalArgumentException("Solo la persona destinataria puede aceptar la solicitud.");
        }
        state = FriendshipState.ACTIVE;
        acceptedAt = Objects.requireNonNull(now, "now");
    }

    public void decline(Account decliningPerson) {
        requirePending();
        requireParticipant(decliningPerson);
        if (decliningPerson.getId().equals(requestedBy.getId())) {
            throw new IllegalArgumentException("Solo la persona destinataria puede rechazar la solicitud.");
        }
        state = FriendshipState.DECLINED;
    }

    public void end(Account endingPerson, OffsetDateTime now) {
        if (state != FriendshipState.ACTIVE) {
            throw new IllegalStateException("Solo una amistad activa se puede terminar.");
        }
        requireParticipant(endingPerson);
        state = FriendshipState.ENDED;
        endedAt = Objects.requireNonNull(now, "now");
    }

    public void requestAgain(Account requester, OffsetDateTime now) {
        if (state != FriendshipState.ENDED && state != FriendshipState.DECLINED) {
            throw new IllegalStateException("Solo una relación terminada o rechazada se puede solicitar nuevamente.");
        }
        requireParticipant(requester);
        state = FriendshipState.PENDING;
        requestedBy = requester;
        createdAt = Objects.requireNonNull(now, "now");
        acceptedAt = null;
        endedAt = null;
    }

    private void requirePending() {
        if (state != FriendshipState.PENDING) {
            throw new IllegalStateException("La solicitud ya no está pendiente.");
        }
    }

    private void requireParticipant(Account account) {
        if (account == null || (!account.getId().equals(personOne.getId())
                && !account.getId().equals(personTwo.getId()))) {
            throw new IllegalArgumentException("La cuenta no participa en esta relación.");
        }
    }

    private static void requireDifferentPeople(Account first, Account second) {
        if (first == null || second == null || first.getId().equals(second.getId())) {
            throw new IllegalArgumentException("Una amistad requiere dos personas distintas.");
        }
    }

    private static void requirePerson(Account account) {
        if (account.getAccountType() != AccountType.PERSON) {
            throw new IllegalArgumentException("Las amistades solo pueden vincular cuentas personales.");
        }
    }
}
