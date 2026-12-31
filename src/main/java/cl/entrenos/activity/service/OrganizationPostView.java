package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.OrganizationPostCategory;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

public record OrganizationPostView(UUID id, UUID organizationId, String organizationName,
        String organizationType, UUID activityId, String activityTitle, OrganizationPostCategory category,
        String title, String body, String commune, String location, OffsetDateTime activityStartsAt,
        OffsetDateTime publishedAt, OffsetDateTime expiresAt, boolean highlighted, boolean visible) {

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.of("America/Santiago"));

    public String getActivityStartsAtLabel() { return DATE_FORMAT.format(activityStartsAt); }
    public String getExpiresAtLabel() { return DATE_FORMAT.format(expiresAt); }
}