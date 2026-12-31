package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

public record ActivityParticipantView(
        String displayName,
        ActivityEnrollmentStatus status,
        boolean showPhotoInActivity,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<String> interests) {
}
