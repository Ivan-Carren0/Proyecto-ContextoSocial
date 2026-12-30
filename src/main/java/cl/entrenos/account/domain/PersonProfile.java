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

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "person_profile_interest", joinColumns = @JoinColumn(name = "account_id"))
    @Column(name = "interest", nullable = false, length = 40)
    private Set<String> interests = new LinkedHashSet<>();

    protected PersonProfile() {
    }

    public PersonProfile(String displayName, int birthYear, String personalGoal,
                         String commune, Set<String> interests) {
        this.displayName = displayName;
        this.birthYear = birthYear;
        this.personalGoal = personalGoal;
        this.commune = commune;
        this.interests = interests == null ? new LinkedHashSet<>() : new LinkedHashSet<>(interests);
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
}
