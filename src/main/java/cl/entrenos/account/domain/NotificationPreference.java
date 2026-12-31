package cl.entrenos.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "notification_preference")
public class NotificationPreference {

    @Id
    @Column(name = "person_id", nullable = false)
    private UUID personId;

    @Column(
            name = "event_reminder_enabled",
            nullable = false
    )
    private boolean eventReminderEnabled;

    @Column(
            name = "nearby_enabled",
            nullable = false
    )
    private boolean nearbyEnabled;

    @Column(
            name = "updated_at",
            nullable = false
    )
    private OffsetDateTime updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected NotificationPreference() {
    }

    public NotificationPreference(
            Account person,
            OffsetDateTime now
    ) {

        Objects.requireNonNull(
                person,
                "La persona es obligatoria."
        );

        Objects.requireNonNull(
                now,
                "La fecha de creación es obligatoria."
        );

        if (person.getAccountType() != AccountType.PERSON
                || !person.isEligibleForAccess()) {

            throw new IllegalArgumentException(
                    "Las preferencias requieren una cuenta personal activa."
            );
        }

        this.personId = Objects.requireNonNull(
                person.getId(),
                "La cuenta debe tener un identificador."
        );

        this.eventReminderEnabled = false;

        this.nearbyEnabled = false;

        this.updatedAt = now.withOffsetSameInstant(
                ZoneOffset.UTC
        );
    }

    public void updateEventReminder(
            boolean enabled,
            OffsetDateTime now
    ) {

        Objects.requireNonNull(
                now,
                "La fecha de actualización es obligatoria."
        );

        this.eventReminderEnabled = enabled;

        this.updatedAt = now.withOffsetSameInstant(
                ZoneOffset.UTC
        );
    }

    public void updateNearbyNotifications(
            boolean enabled,
            OffsetDateTime now
    ) {

        Objects.requireNonNull(
                now,
                "La fecha de actualización es obligatoria."
        );

        this.nearbyEnabled = enabled;

        this.updatedAt = now.withOffsetSameInstant(
                ZoneOffset.UTC
        );
    }

    public UUID getPersonId() {
        return personId;
    }

    public boolean isEventReminderEnabled() {
        return eventReminderEnabled;
    }

    public boolean isNearbyEnabled() {
        return nearbyEnabled;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}