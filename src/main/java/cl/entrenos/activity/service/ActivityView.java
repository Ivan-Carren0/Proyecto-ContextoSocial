package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.Activity;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;

/** Shared activity projection for search cards and the later RF-12 detail page. */
public record ActivityView(
        UUID id,
        String title,
        String category,
        OffsetDateTime startsAt,
        String organizerName,
        String location,
        String commune,
        String description,
        int durationMinutes,
        int capacity,
        Set<String> accessibilityOptions,
        BigDecimal distanceKm) {

    public static ActivityView from(Activity activity, OffsetDateTime startsAt, String organizerName,
                                    BigDecimal distanceKm) {
        return new ActivityView(activity.getId(), activity.getTitle(), activity.getCategory(),
                startsAt, organizerName, activity.getLocation(), activity.getCommune(), activity.getDescription(),
                activity.getDurationMinutes(), activity.getCapacity(), activity.getAccessibilityOptions(), distanceKm);
    }
}
