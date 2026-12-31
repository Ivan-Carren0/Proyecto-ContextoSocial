package cl.entrenos.activity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class SavedActivityId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "person_account_id", nullable = false)
    private UUID personAccountId;

    @Column(name = "activity_id", nullable = false)
    private UUID activityId;

    protected SavedActivityId() {
    }

    public SavedActivityId(UUID personAccountId, UUID activityId) {
        this.personAccountId = Objects.requireNonNull(personAccountId);
        this.activityId = Objects.requireNonNull(activityId);
    }

    public UUID getPersonAccountId() {
        return personAccountId;
    }

    public UUID getActivityId() {
        return activityId;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SavedActivityId that)) {
            return false;
        }
        return Objects.equals(personAccountId, that.personAccountId)
                && Objects.equals(activityId, that.activityId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(personAccountId, activityId);
    }
}
