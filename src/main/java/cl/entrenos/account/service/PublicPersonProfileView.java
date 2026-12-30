package cl.entrenos.account.service;

import java.util.Set;

public record PublicPersonProfileView(
        String displayName,
        String email,
        String personalGoal,
        String commune,
        Set<String> interests) {

    public PublicPersonProfileView {
        interests = Set.copyOf(interests);
    }
}
