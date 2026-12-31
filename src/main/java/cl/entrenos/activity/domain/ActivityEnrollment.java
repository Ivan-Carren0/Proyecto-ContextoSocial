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

    protected ActivityEnrollment() {
    }

    public ActivityEnrollment(Account person, Activity activity, OffsetDateTime now) {
        this.id = UUID.randomUUID();
        this.person = Objects.requireNonNull(person);
        this.activity = Objects.requireNonNull(activity);
        this.status = ActivityEnrollmentStatus.CONFIRMED;
        this.registeredAt = Objects.requireNonNull(now);
        this.updatedAt = now;
    }

    public void confirmAgain(OffsetDateTime now) {
        status = ActivityEnrollmentStatus.CONFIRMED;
        registeredAt = Objects.requireNonNull(now);
        updatedAt = now;
        reminderViewedAt = null;
    }

    public void markCancelled(OffsetDateTime now) {
        status = ActivityEnrollmentStatus.CANCELLED;
        updatedAt = Objects.requireNonNull(now);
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
}
