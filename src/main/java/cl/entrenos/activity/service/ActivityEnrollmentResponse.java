package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.ActivityEnrollmentStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ActivityEnrollmentResponse(
        UUID enrollmentId,
        ActivityEnrollmentStatus status,
        ActivitySummary activity,
        int occupiedSlots,
        int availableSlots,
        boolean needsSoonIndicator,
        boolean reminderUnread) {

    public record ActivitySummary(
            UUID id,
            String title,
            String category,
            OffsetDateTime startsAt,
            int durationMinutes,
            int capacity,
            String location,
            String commune) {
    }
}
