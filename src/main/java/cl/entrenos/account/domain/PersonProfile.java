package cl.entrenos.account.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "person_profile")
public class PersonProfile {

    @Id
    @Column(name = "account_id")
    private UUID accountId;

    @OneToOne(optional = false)
    @jakarta.persistence.MapsId
    @JoinColumn(name = "account_id")
    private Account account;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Column(name = "birth_year", nullable = false)
    private int birthYear;

    @Column(name = "personal_goal", length = 120)
    private String personalGoal;

    @Column(length = 100)
    private String commune;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(name = "text_size", nullable = false, length = 16)
    private TextSize textSize = TextSize.STANDARD;

    @Column(name = "support_needs", length = 2000)
    private String supportNeeds;

    @Column(name = "show_photo_in_activity", nullable = false)
    private boolean showPhotoInActivity;

    @Column(name = "show_interests_in_activity", nullable = false)
    private boolean showInterestsInActivity;

    @Column(name = "location_enabled", nullable = false)
    private boolean locationEnabled;

    @Column(name = "approximate_latitude", precision = 6, scale = 4)
    private BigDecimal approximateLatitude;

    @Column(name = "approximate_longitude", precision = 7, scale = 4)
    private BigDecimal approximateLongitude;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "person_profile_interest", joinColumns = @JoinColumn(name = "account_id"))
    @Column(name = "interest", nullable = false, length = 40)
    private Set<String> interests = new LinkedHashSet<>();

    protected PersonProfile() {
    }

    public PersonProfile(String displayName, int birthYear, String personalGoal,
                         String commune, Set<String> interests) {
        this(displayName, birthYear, personalGoal, commune, interests, TextSize.STANDARD, null);
    }

    public PersonProfile(String displayName, int birthYear, String personalGoal,
                         String commune, Set<String> interests, TextSize textSize, String supportNeeds) {
        this.displayName = displayName;
        this.birthYear = birthYear;
        this.personalGoal = personalGoal;
        this.commune = commune;
        this.interests = interests == null ? new LinkedHashSet<>() : new LinkedHashSet<>(interests);
        this.textSize = textSize == null ? TextSize.STANDARD : textSize;
        this.supportNeeds = supportNeeds;
    }

    void attachTo(Account account) {
        this.account = account;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public int getBirthYear() {
        return birthYear;
    }

    public String getPersonalGoal() {
        return personalGoal;
    }

    public String getCommune() {
        return commune;
    }

    public Set<String> getInterests() {
        return Set.copyOf(interests);
    }

    public TextSize getTextSize() {
        return textSize;
    }

    public String getSupportNeeds() {
        return supportNeeds;
    }

    public boolean isShowPhotoInActivity() {
        return showPhotoInActivity;
    }

    public boolean isShowInterestsInActivity() {
        return showInterestsInActivity;
    }

    public boolean isLocationEnabled() {
        return locationEnabled;
    }

    public BigDecimal getApproximateLatitude() {
        return approximateLatitude;
    }

    public BigDecimal getApproximateLongitude() {
        return approximateLongitude;
    }

    public void updateLocationPreference(boolean enabled, LocationCoordinates coordinates) {
        if (enabled && coordinates == null) {
            throw new IllegalArgumentException("Solicita la ubicación o continúa con la comuna manual.");
        }
        locationEnabled = enabled;
        approximateLatitude = enabled ? coordinates.latitude() : null;
        approximateLongitude = enabled ? coordinates.longitude() : null;
    }

    public void updateProfile(String displayName, int birthYear, String personalGoal, String commune,
                              Set<String> interests, TextSize textSize, String supportNeeds) {
        this.displayName = displayName;
        this.birthYear = birthYear;
        this.personalGoal = personalGoal;
        this.commune = commune;
        this.interests = interests == null ? new LinkedHashSet<>() : new LinkedHashSet<>(interests);
        this.textSize = textSize;
        this.supportNeeds = supportNeeds;
    }

    public void updateActivityPrivacyPreferences(boolean showPhoto, boolean showInterests) {
        this.showPhotoInActivity = showPhoto;
        this.showInterestsInActivity = showInterests;
    }
}
