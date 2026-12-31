package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.OrganizationPostCategory;
import java.time.OffsetDateTime;
import java.util.UUID;

public record OrganizationPostView(UUID id, UUID organizationId, String organizationName,
        String organizationType, UUID activityId, String activityTitle, OrganizationPostCategory category,
        String title, String body, String commune, String location, OffsetDateTime activityStartsAt,
        OffsetDateTime publishedAt, OffsetDateTime expiresAt, boolean highlighted, boolean visible) {
}