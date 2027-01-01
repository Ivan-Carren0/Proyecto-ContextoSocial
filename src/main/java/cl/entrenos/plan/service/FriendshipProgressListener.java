package cl.entrenos.plan.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.plan.domain.GoalProgressEvent;
import cl.entrenos.plan.domain.GoalProgressEventType;
import cl.entrenos.plan.event.FriendshipAcceptedEvent;
import cl.entrenos.plan.persistence.GoalProgressEventRepository;
import cl.entrenos.trust.domain.FriendshipState;
import cl.entrenos.trust.persistence.FriendshipAcceptanceProjection;
import cl.entrenos.trust.persistence.FriendshipRepository;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

@Component
public class FriendshipProgressListener {

    private static final Duration PERSISTED_TIMESTAMP_PRECISION =
            Duration.ofNanos(1_000);

    private final AccountRepository accountRepository;

    private final GoalProgressEventRepository
            progressRepository;

    private final FriendshipRepository friendshipRepository;

    private final PersonalPlanPolicy policy;

    private final Clock clock;

    public FriendshipProgressListener(
            AccountRepository accountRepository,
            GoalProgressEventRepository progressRepository,
            FriendshipRepository friendshipRepository,
            PersonalPlanPolicy policy,
            Clock clock
    ) {

        this.accountRepository = accountRepository;
        this.progressRepository = progressRepository;
        this.friendshipRepository = friendshipRepository;
        this.policy = policy;
        this.clock = clock;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onFriendshipAccepted(
            FriendshipAcceptedEvent event
    ) {

        FriendshipAcceptanceProjection friendship =
                friendshipRepository.findAcceptanceById(
                                event.friendshipId())
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "La amistad aceptada no existe."
                                )
                        );

        Set<UUID> canonicalParticipants = Set.of(
                friendship.getPersonOneId(),
                friendship.getPersonTwoId()
        );
        Instant canonicalAcceptedAt = friendship.getAcceptedAt() == null
                ? null
                : friendship.getAcceptedAt().toInstant();

        if (friendship.getState() != FriendshipState.ACTIVE
                || canonicalAcceptedAt == null
                || !canonicalParticipants.equals(Set.of(
                        event.firstPersonId(),
                        event.secondPersonId()
                ))
                || !timestampsMatchAtPersistencePrecision(
                        canonicalAcceptedAt,
                        event.acceptedAt()
                )) {

            throw new IllegalStateException(
                    "El evento no coincide con una amistad aceptada."
            );
        }

        UUID firstId = event.firstPersonId();
        UUID secondId = event.secondPersonId();

        UUID lowerId = firstId.compareTo(secondId) < 0
                ? firstId
                : secondId;

        UUID higherId = lowerId.equals(firstId)
                ? secondId
                : firstId;

        Account firstPerson = accountRepository
                .findByIdForUpdate(lowerId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "No existe una de las personas."
                        )
                );

        Account secondPerson = accountRepository
                .findByIdForUpdate(higherId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "No existe una de las personas."
                        )
                );

        Instant now = clock.instant();

        if (!policy.qualifiesForFriendshipProgress(
                firstPerson,
                secondPerson,
                true,
                canonicalAcceptedAt,
                now
        )) {

            throw new IllegalStateException(
                    "La amistad no cumple los requisitos de progreso."
            );
        }

        OffsetDateTime acceptedAt =
                OffsetDateTime.ofInstant(
                        canonicalAcceptedAt,
                        ZoneOffset.UTC
                );

        OffsetDateTime createdAt =
                OffsetDateTime.ofInstant(
                        now,
                        ZoneOffset.UTC
                );

        registerProgress(
                firstPerson,
                event.friendshipId(),
                acceptedAt,
                createdAt
        );

        registerProgress(
                secondPerson,
                event.friendshipId(),
                acceptedAt,
                createdAt
        );
    }

    private boolean timestampsMatchAtPersistencePrecision(
            Instant canonicalAcceptedAt,
            Instant eventAcceptedAt
    ) {

        return Duration.between(canonicalAcceptedAt, eventAcceptedAt)
                .abs()
                .compareTo(PERSISTED_TIMESTAMP_PRECISION) <= 0;
    }

    private void registerProgress(
            Account person,
            UUID friendshipId,
            OffsetDateTime acceptedAt,
            OffsetDateTime createdAt
    ) {

        boolean alreadyRegistered = progressRepository
                .existsByPerson_IdAndEventTypeAndSourceId(
                        person.getId(),
                        GoalProgressEventType.FRIENDSHIP_ACCEPTED,
                        friendshipId
                );

        if (alreadyRegistered) {
            return;
        }

        progressRepository.save(
                GoalProgressEvent.friendshipAccepted(
                        person,
                        friendshipId,
                        acceptedAt,
                        createdAt
                )
        );
    }
}
