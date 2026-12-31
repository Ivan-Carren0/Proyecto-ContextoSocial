package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.ActivityStatus;

import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

public record ActivityManagementView(
        UUID id,
        String title,
        String category,
        String description,
        OffsetDateTime startsAt,
        int durationMinutes,
        int capacity,
        int confirmedParticipants,
        int availableSlots,
        String location,
        String commune,
        BigDecimal locationLatitude,
        BigDecimal locationLongitude,
        Set<String> accessibilityOptions,
        ActivityStatus status) {
}
