package cl.entrenos.activity.persistence;

import cl.entrenos.activity.domain.ActivityEnrollmentStatus;

import java.util.UUID;

public interface ActivityParticipantProjection {
    UUID getPersonId();

    String getDisplayName();

    boolean isShowPhotoInActivity();

    boolean isShowInterestsInActivity();

    String getInterest();

    ActivityEnrollmentStatus getStatus();
}
