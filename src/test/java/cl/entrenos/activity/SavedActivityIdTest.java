package cl.entrenos.activity;

import cl.entrenos.activity.domain.SavedActivityId;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SavedActivityIdTest {

    @Test
    void compositeIdentityIncludesBothPersonAndActivity() {
        UUID personId = UUID.randomUUID();
        UUID activityId = UUID.randomUUID();
        SavedActivityId same = new SavedActivityId(personId, activityId);
        SavedActivityId samePair = new SavedActivityId(personId, activityId);

        assertThat(same).isEqualTo(samePair);
        assertThat(same.hashCode()).isEqualTo(samePair.hashCode());
        assertThat(same).isNotEqualTo(new SavedActivityId(UUID.randomUUID(), activityId));
        assertThat(same).isNotEqualTo(new SavedActivityId(personId, UUID.randomUUID()));
    }
}
