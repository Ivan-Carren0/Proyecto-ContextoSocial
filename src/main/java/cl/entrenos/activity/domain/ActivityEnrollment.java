package cl.entrenos.activity.domain;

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
import jakarta.persistence.UniqueConstraint;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "activity_enrollment", uniqueConstraints = @UniqueConstraint(
        name = "uq_activity_enrollment_person_activity",
        columnNames = {"person_account_id", "activity_id"}))
public class ActivityEnrollment {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_account_id", nullable = false)
    private Account person;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "activity_id", nullable = false)
    private Activity activity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ActivityEnrollmentStatus status;

    @Column(name = "registered_at", nullable = false)
    private OffsetDateTime registeredAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "reminder_viewed_at")
    private OffsetDateTime reminderViewedAt;

    @Column(name = "share_support_needs", nullable = false)
    private boolean shareSupportNeeds;

    protected ActivityEnrollment() {
    }

    public ActivityEnrollment(
            Account person,
            Activity activity,
            OffsetDateTime now) {

        this.id = UUID.randomUUID();
        this.person = Objects.requireNonNull(person);
        this.activity = Objects.requireNonNull(activity);
        this.status = ActivityEnrollmentStatus.CONFIRMED;
        this.registeredAt = Objects.requireNonNull(now);
        this.updatedAt = now;
        this.shareSupportNeeds = false;
    }

    public void confirmAgain(OffsetDateTime now) {
        status = ActivityEnrollmentStatus.CONFIRMED;
        registeredAt = Objects.requireNonNull(now);
        updatedAt = now;
        reminderViewedAt = null;
        shareSupportNeeds = false;
    }

    public void markCancelled(OffsetDateTime now) {
        status = ActivityEnrollmentStatus.CANCELLED;
        updatedAt = Objects.requireNonNull(now);
        shareSupportNeeds = false;
    }

    public void changeSupportNeedsConsent(
            boolean shareSupportNeeds,
            OffsetDateTime now) {

        Objects.requireNonNull(now);

        if (status != ActivityEnrollmentStatus.CONFIRMED) {
            throw new IllegalStateException(
                    "La inscripción debe estar confirmada.");
        }

        if (activity.getStatus() != ActivityStatus.PUBLISHED) {
            throw new IllegalStateException(
                    "La actividad debe estar publicada.");
        }

        OffsetDateTime endsAt = activity.getStartsAt()
                .plusMinutes(activity.getDurationMinutes());

        if (now.isBefore(registeredAt) || !now.isBefore(endsAt)) {
            throw new IllegalStateException(
                    "El consentimiento no se puede modificar fuera del período de participación.");
        }

        this.shareSupportNeeds = shareSupportNeeds;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public Account getPerson() {
        return person;
    }

    public Activity getActivity() {
        return activity;
    }

    public ActivityEnrollmentStatus getStatus() {
        return status;
    }

    public OffsetDateTime getRegisteredAt() {
        return registeredAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public OffsetDateTime getReminderViewedAt() {
        return reminderViewedAt;
    }

    public boolean isShareSupportNeeds() {
        return shareSupportNeeds;
    }
}