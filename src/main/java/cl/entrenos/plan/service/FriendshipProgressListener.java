package cl.entrenos.plan.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.plan.domain.GoalProgressEvent;
import cl.entrenos.plan.domain.GoalProgressEventType;
import cl.entrenos.plan.event.FriendshipAcceptedEvent;
import cl.entrenos.plan.persistence.GoalProgressEventRepository;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Component
public class FriendshipProgressListener {

    private final AccountRepository accountRepository;

    private final GoalProgressEventRepository
            progressRepository;

    private final PersonalPlanPolicy policy;

    private final Clock clock;

    public FriendshipProgressListener(
            AccountRepository accountRepository,
            GoalProgressEventRepository progressRepository,
            PersonalPlanPolicy policy,
            Clock clock
    ) {

        this.accountRepository = accountRepository;
        this.progressRepository = progressRepository;
        this.policy = policy;
        this.clock = clock;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onFriendshipAccepted(
            FriendshipAcceptedEvent event
    ) {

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
                event.acceptedAt(),
                now
        )) {

            throw new IllegalStateException(
                    "La amistad no cumple los requisitos de progreso."
            );
        }

        OffsetDateTime acceptedAt =
                OffsetDateTime.ofInstant(
                        event.acceptedAt(),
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