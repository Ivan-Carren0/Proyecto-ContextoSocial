package cl.entrenos.activity.service;

import cl.entrenos.activity.domain.OrganizationPostCategory;
import java.util.UUID;

public record OrganizationPostCommand(UUID activityId, OrganizationPostCategory category,
        String title, String body, String commune) {
}