package cl.entrenos.activity.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record CreatorActivityCancelledEvent(
        UUID activityId,
        OffsetDateTime occurredAt,
        List<UUID> noticeIds) {
    public CreatorActivityCancelledEvent {
        noticeIds = List.copyOf(noticeIds);
    }
}
