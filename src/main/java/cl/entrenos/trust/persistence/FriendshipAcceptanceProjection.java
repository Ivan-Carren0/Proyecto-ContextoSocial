package cl.entrenos.trust.persistence;

import cl.entrenos.trust.domain.FriendshipState;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface FriendshipAcceptanceProjection {

    UUID getFriendshipId();

    UUID getPersonOneId();

    UUID getPersonTwoId();

    FriendshipState getState();

    OffsetDateTime getAcceptedAt();
}
