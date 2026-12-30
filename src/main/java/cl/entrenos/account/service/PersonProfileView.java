package cl.entrenos.account.service;

import cl.entrenos.account.domain.TextSize;

import java.util.Set;
import java.util.UUID;

public record PersonProfileView(
        UUID accountId,
        String email,
        String displayName,
        int birthYear,
        String personalGoal,
        String commune,
        Set<String> interests,
        TextSize textSize,
        String supportNeeds,
        boolean locationEnabled) {

    public PersonProfileView {
        interests = Set.copyOf(interests);
    }
}
