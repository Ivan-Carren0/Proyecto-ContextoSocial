package cl.entrenos.account.service;

import cl.entrenos.account.domain.TextSize;

import java.util.LinkedHashSet;
import java.util.Set;

public record UpdatePersonProfileCommand(
        String displayName,
        Integer birthYear,
        String personalGoal,
        String commune,
        Set<String> interests,
        TextSize textSize,
        String supportNeeds) {

    public UpdatePersonProfileCommand {
        interests = interests == null ? Set.of() : Set.copyOf(new LinkedHashSet<>(interests));
    }
}
