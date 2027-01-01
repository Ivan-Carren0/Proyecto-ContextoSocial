package cl.entrenos.plan.domain;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(
        name = "goal_progress_event",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_goal_progress_event_source",
                columnNames = {
                        "person_id",
                        "event_type",
                        "source_id"
                }
        )
)
public class GoalProgressEvent {

    @Id
    private UUID id;

    @ManyToOne(
            fetch = FetchType.LAZY,
            optional = false
    )
    @JoinColumn(
            name = "person_id",
            nullable = false,
            updatable = false
    )
    private Account person;

    @Enumerated(EnumType.STRING)
    @Column(
            name = "event_type",
            nullable = false,
            updatable = false,
            length = 32
    )
    private GoalProgressEventType eventType;

    @Column(
            name = "source_id",
            nullable = false,
            updatable = false
    )
    private UUID sourceId;

    @Column(
            name = "occurred_at",
            nullable = false,
            updatable = false
    )
    private OffsetDateTime occurredAt;

    @Column(
            name = "created_at",
            nullable = false,
            updatable = false
    )
    private OffsetDateTime createdAt;

    protected GoalProgressEvent() {
    }

    private GoalProgressEvent(
            Account person,
            GoalProgressEventType eventType,
            UUID sourceId,
            OffsetDateTime occurredAt,
            OffsetDateTime createdAt
    ) {

        Objects.requireNonNull(
                person,
                "La persona es obligatoria."
        );

        Objects.requireNonNull(
                eventType,
                "El tipo de evento es obligatorio."
        );

        Objects.requireNonNull(
                sourceId,
                "El identificador de origen es obligatorio."
        );

        Objects.requireNonNull(
                occurredAt,
                "La fecha del evento es obligatoria."
        );

        Objects.requireNonNull(
                createdAt,
                "La fecha de registro es obligatoria."
        );

        if (person.getAccountType() != AccountType.PERSON
                || !person.isEligibleForAccess()) {

            throw new IllegalArgumentException(
                    "El progreso requiere una cuenta personal activa."
            );
        }

        if (occurredAt.isAfter(createdAt)) {

            throw new IllegalArgumentException(
                    "El evento no puede ocurrir después de su registro."
            );
        }

        this.id = UUID.randomUUID();

        this.person = person;

        this.eventType = eventType;

        this.sourceId = sourceId;

        this.occurredAt = occurredAt.withOffsetSameInstant(
                ZoneOffset.UTC
        );

        this.createdAt = createdAt.withOffsetSameInstant(
                ZoneOffset.UTC
        );
    }

    public static GoalProgressEvent activityCompleted(
            Account person,
            UUID activityId,
            OffsetDateTime completedAt,
            OffsetDateTime createdAt
    ) {

        return new GoalProgressEvent(
                person,
                GoalProgressEventType.ACTIVITY_COMPLETED,
                activityId,
                completedAt,
                createdAt
        );
    }

    public static GoalProgressEvent friendshipAccepted(
            Account person,
            UUID friendshipId,
            OffsetDateTime acceptedAt,
            OffsetDateTime createdAt
    ) {

        return new GoalProgressEvent(
                person,
                GoalProgressEventType.FRIENDSHIP_ACCEPTED,
                friendshipId,
                acceptedAt,
                createdAt
        );
    }

    public UUID getId() {
        return id;
    }

    public Account getPerson() {
        return person;
    }

    public GoalProgressEventType getEventType() {
        return eventType;
    }

    public UUID getSourceId() {
        return sourceId;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}