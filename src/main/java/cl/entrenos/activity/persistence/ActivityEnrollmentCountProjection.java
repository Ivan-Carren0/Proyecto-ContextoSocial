package cl.entrenos.activity.persistence;

import java.util.UUID;

public interface ActivityEnrollmentCountProjection {
    UUID getActivityId();

    Long getOccupiedSlots();
}
