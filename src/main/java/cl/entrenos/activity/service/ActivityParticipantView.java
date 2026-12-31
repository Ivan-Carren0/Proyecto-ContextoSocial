package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.ActivityEnrollmentStatus;

public record ActivityParticipantView(String displayName, ActivityEnrollmentStatus status) {
}
