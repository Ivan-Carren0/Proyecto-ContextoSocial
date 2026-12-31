package cl.entrenos.activity.persistence;

import java.util.UUID;

public interface EnrollmentCancellationRecipientProjection {
    UUID getPersonId();

    String getEmail();

    String getActivityTitle();
}
