package cl.entrenos.plan.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record FriendshipAcceptedEvent(
        UUID friendshipId,
        UUID firstPersonId,
        UUID secondPersonId,
        Instant acceptedAt
) {

    public FriendshipAcceptedEvent {

        Objects.requireNonNull(friendshipId, "La amistad debe tener un identificador.");

        Objects.requireNonNull(firstPersonId, "La primera persona es obligatoria.");

        Objects.requireNonNull(secondPersonId, "La segunda persona es obligatoria.");

        Objects.requireNonNull(acceptedAt, "La fecha de aceptación es obligatoria.");

        if (firstPersonId.equals(secondPersonId)) {
            throw new IllegalArgumentException("Una persona no puede establecer amistad consigo misma.");
        }
    }
}