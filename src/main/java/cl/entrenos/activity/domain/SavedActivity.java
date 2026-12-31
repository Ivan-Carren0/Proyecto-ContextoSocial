package cl.entrenos.activity.domain;

import cl.entrenos.account.domain.Account;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

import java.util.Objects;

@Entity
@Table(name = "saved_activity")
public class SavedActivity {

    @EmbeddedId
    private SavedActivityId id;

    @MapsId("personAccountId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_account_id", nullable = false)
    private Account person;

    @MapsId("activityId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "activity_id", nullable = false)
    private Activity activity;

    protected SavedActivity() {
    }

    public SavedActivity(Account person, Activity activity) {
        this.person = Objects.requireNonNull(person);
        this.activity = Objects.requireNonNull(activity);
        this.id = new SavedActivityId(person.getId(), activity.getId());
    }

    public SavedActivityId getId() {
        return id;
    }

    public Account getPerson() {
        return person;
    }

    public Activity getActivity() {
        return activity;
    }
}
