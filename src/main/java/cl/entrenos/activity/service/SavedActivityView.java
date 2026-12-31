package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.Activity;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;

public record SavedActivityView(
        UUID activityId,
        String title,
        String category,
        OffsetDateTime startsAt,
        String location) {

    private static final ZoneId PRESENTATION_ZONE = ZoneId.of("America/Santiago");

    public static SavedActivityView from(Activity activity) {
        return new SavedActivityView(activity.getId(), activity.getTitle(), activity.getCategory(),
                activity.getStartsAt().atZoneSameInstant(PRESENTATION_ZONE).toOffsetDateTime(),
                activity.getLocation());
    }
}
