package cl.entrenos.activity.web;

import jakarta.validation.constraints.NotNull;

public record ActivityParticipantPrivacyRequest(
        @NotNull Boolean showPhotoInActivity,
        @NotNull Boolean showInterestsInActivity) {
}
