package cl.entrenos.trust.service;

import java.util.UUID;

/** Minimal identifier returned for a trusted friendship or blocked-user entry. */
public record TrustedPersonSummary(UUID accountId, String displayName) {
}
