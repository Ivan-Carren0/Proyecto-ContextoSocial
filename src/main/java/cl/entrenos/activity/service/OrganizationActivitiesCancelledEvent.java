package cl.entrenos.activity.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record OrganizationActivitiesCancelledEvent(UUID organizationId, List<UUID> activityIds, OffsetDateTime occurredAt)
{
    public OrganizationActivitiesCancelledEvent { activityIds = List.copyOf(activityIds); }
}