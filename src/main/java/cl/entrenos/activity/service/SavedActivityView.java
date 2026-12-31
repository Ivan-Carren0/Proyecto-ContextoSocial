package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.Activity;

import java.time.OffsetDateTime;
import java.util.UUID;

public record SavedActivityView(
        UUID activityId,
        String title,
        String category,
        OffsetDateTime startsAt,
        String location) {

    public static SavedActivityView from(Activity activity) {
        return new SavedActivityView(activity.getId(), activity.getTitle(), activity.getCategory(),
                activity.getStartsAt(), activity.getLocation());
    }
}
