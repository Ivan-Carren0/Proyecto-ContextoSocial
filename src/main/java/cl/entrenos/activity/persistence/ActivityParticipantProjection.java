package cl.entrenos.activity.persistence;

import cl.entrenos.activity.domain.ActivityEnrollmentStatus;

public interface ActivityParticipantProjection {
    String getDisplayName();

    ActivityEnrollmentStatus getStatus();
}
