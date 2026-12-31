package cl.entrenos.activity.domain;

import cl.entrenos.account.domain.Account;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "activity")
public class Activity {

    @Id
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "creator_account_id", nullable = false)
    private Account creator;

    @Column(nullable = false, length = 120)
    private String title;

    @Column(nullable = false, length = 80)
    private String category;

    @Column(length = 2000)
    private String description;

    @Column(name = "starts_at", nullable = false)
    private OffsetDateTime startsAt;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(nullable = false)
    private int capacity;

    @Column(name = "location_text", nullable = false, length = 200)
    private String location;

    @Column(length = 100)
    private String commune;

    @Column(name = "location_latitude", precision = 6, scale = 4)
    private BigDecimal locationLatitude;

    @Column(name = "location_longitude", precision = 7, scale = 4)
    private BigDecimal locationLongitude;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
            name = "activity_accessibility_option",
            joinColumns = @JoinColumn(name = "activity_id")
    )
    @Column(name = "option_text", nullable = false, length = 200)
    private Set<String> accessibilityOptions = new LinkedHashSet<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ActivityStatus status;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected Activity() {
    }

    public Activity(
            Account creator,
            String title,
            String category,
            String description,
            OffsetDateTime startsAt,
            int durationMinutes,
            int capacity,
            String location,
            Set<String> accessibilityOptions,
            OffsetDateTime createdAt) {

        this(creator, title, category, description, startsAt, durationMinutes, capacity,
                location, accessibilityOptions, createdAt, null, null);
    }

    public Activity(
            Account creator,
            String title,
            String category,
            String description,
            OffsetDateTime startsAt,
            int durationMinutes,
            int capacity,
            String location,
            Set<String> accessibilityOptions,
            OffsetDateTime createdAt,
            String commune,
            ActivityCoordinates coordinates) {

        this.id = UUID.randomUUID();
        this.creator = creator;
        this.title = title;
        this.category = category;
        this.description = description;
        this.startsAt = startsAt;
        this.durationMinutes = durationMinutes;
        this.capacity = capacity;
        this.location = location;
        this.commune = commune;
        this.locationLatitude = coordinates == null ? null : coordinates.latitude();
        this.locationLongitude = coordinates == null ? null : coordinates.longitude();

        this.accessibilityOptions = accessibilityOptions == null
                ? new LinkedHashSet<>()
                : new LinkedHashSet<>(accessibilityOptions);

        this.status = ActivityStatus.PUBLISHED;
        this.createdAt = createdAt;
    }

    public boolean cancelForOrganizationRevocation(OffsetDateTime now) {

        if (status != ActivityStatus.PUBLISHED) {
            return false;
        }

        if (!startsAt.plusMinutes(durationMinutes).isAfter(now)) {
            return false;
        }

        status = ActivityStatus.CANCELLED;

        return true;
    }

    public void updateDetails(
            String title,
            String category,
            String description,
            OffsetDateTime startsAt,
            int durationMinutes,
            int capacity,
            String location,
            String commune,
            ActivityCoordinates coordinates,
            Set<String> accessibilityOptions) {
        if (status != ActivityStatus.PUBLISHED) {
            throw new IllegalStateException("Solo se puede editar una actividad publicada.");
        }
        this.title = title;
        this.category = category;
        this.description = description;
        this.startsAt = startsAt;
        this.durationMinutes = durationMinutes;
        this.capacity = capacity;
        this.location = location;
        this.commune = commune;
        this.locationLatitude = coordinates == null ? null : coordinates.latitude();
        this.locationLongitude = coordinates == null ? null : coordinates.longitude();
        this.accessibilityOptions = accessibilityOptions == null
                ? new LinkedHashSet<>() : new LinkedHashSet<>(accessibilityOptions);
    }

    public boolean cancelByCreator() {
        if (status != ActivityStatus.PUBLISHED) {
            return false;
        }
        status = ActivityStatus.CANCELLED;
        return true;
    }

    public UUID getId() {
        return id;
    }

    public Account getCreator() {
        return creator;
    }

    public String getTitle() {
        return title;
    }

    public String getCategory() {
        return category;
    }

    public String getDescription() {
        return description;
    }

    public OffsetDateTime getStartsAt() {
        return startsAt;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public int getCapacity() {
        return capacity;
    }

    public String getLocation() {
        return location;
    }

    public String getCommune() {
        return commune;
    }

    public BigDecimal getLocationLatitude() {
        return locationLatitude;
    }

    public BigDecimal getLocationLongitude() {
        return locationLongitude;
    }

    public Set<String> getAccessibilityOptions() {
        return Set.copyOf(accessibilityOptions);
    }

    public ActivityStatus getStatus() {
        return status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
