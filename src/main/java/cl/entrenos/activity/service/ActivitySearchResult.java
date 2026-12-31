package cl.entrenos.activity.service;

import org.springframework.data.domain.Page;

public record ActivitySearchResult(Page<ActivityView> activities, boolean proximityUnavailable) {
}
