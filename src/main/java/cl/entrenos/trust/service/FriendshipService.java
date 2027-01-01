package cl.entrenos.trust.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.plan.event.FriendshipAcceptedEvent;
import cl.entrenos.trust.domain.Friendship;
import cl.entrenos.trust.domain.FriendshipState;
import cl.entrenos.trust.persistence.AccountBlockRepository;
import cl.entrenos.trust.persistence.FriendshipAcceptanceProjection;
import cl.entrenos.trust.persistence.FriendshipRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class FriendshipService {

    private final AccountRepository accountRepository;
    private final FriendshipRepository friendshipRepository;
    private final AccountBlockRepository accountBlockRepository;
    private final TrustAccessPolicy policy;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public FriendshipService(
            AccountRepository accountRepository,
            FriendshipRepository friendshipRepository,
            AccountBlockRepository accountBlockRepository,
            TrustAccessPolicy policy,
            ApplicationEventPublisher eventPublisher,
            Clock clock
    ) {
        this.accountRepository = accountRepository;
        this.friendshipRepository = friendshipRepository;
        this.accountBlockRepository = accountBlockRepository;
        this.policy = policy;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Transactional
    public FriendshipResult request(
            String authenticatedEmail,
            UUID recipientId
    ) {
        Account requester = requireEligiblePerson(authenticatedEmail);
        if (recipientId == null || requester.getId().equals(recipientId)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Indica a otra persona elegible para solicitar amistad.");
        }

        Participants participants = lockEligibleParticipants(
                requester.getId(), recipientId);
        Account lockedRequester = participants.byId(requester.getId());
        Account recipient = participants.byId(recipientId);
        requireNoActiveBlock(lockedRequester.getId(), recipient.getId());

        Friendship friendship = friendshipRepository
                .findByPersonOne_IdAndPersonTwo_Id(
                        participants.first().getId(),
                        participants.second().getId())
                .orElse(null);

        if (friendship == null) {
            friendship = Friendship.request(
                    lockedRequester, recipient, now());
        } else if (friendship.getState() == FriendshipState.DECLINED
                || friendship.getState() == FriendshipState.ENDED) {
            friendship.requestAgain(lockedRequester, now());
        } else {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Ya existe una solicitud o amistad entre estas personas.");
        }

        friendship = friendshipRepository.saveAndFlush(friendship);
        return result(friendship);
    }

    @Transactional(readOnly = true)
    public List<IncomingFriendshipRequest> getIncomingRequests(
            String authenticatedEmail
    ) {
        Account recipient = requireEligiblePerson(authenticatedEmail);

        return friendshipRepository.findIncomingRequests(
                        recipient.getId(), FriendshipState.PENDING)
                .stream()
                .filter(friendship ->
                        policy.isEligiblePerson(friendship.getRequestedBy()))
                .map(friendship -> new IncomingFriendshipRequest(
                        friendship.getId(),
                        friendship.getRequestedBy().getPersonProfile() == null
                                ? null
                                : friendship.getRequestedBy()
                                        .getPersonProfile().getDisplayName(),
                        friendship.getCreatedAt()))
                .toList();
    }

    @Transactional
    public FriendshipResult decide(
            String authenticatedEmail,
            UUID friendshipId,
            FriendshipDecision decision
    ) {
        if (friendshipId == null || decision == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }

        Account requester = requireEligiblePerson(authenticatedEmail);
        FriendshipAcceptanceProjection summary = friendshipRepository
                .findAcceptanceById(friendshipId)
                .orElseThrow(FriendshipService::friendshipNotFound);

        Participants participants = lockEligibleParticipants(
                summary.getPersonOneId(), summary.getPersonTwoId());
        Account actingPerson = participants.findById(requester.getId());
        if (actingPerson == null) {
            throw forbidden();
        }

        Friendship friendship = friendshipRepository
                .findByIdForUpdate(friendshipId)
                .orElseThrow(FriendshipService::friendshipNotFound);
        requireSameParticipants(friendship, participants);

        boolean isRequester = friendship.getRequestedBy().getId()
                .equals(actingPerson.getId());
        if (decision == FriendshipDecision.ACCEPT
                && friendship.getState() == FriendshipState.ACTIVE) {
            if (isRequester) {
                throw forbidden();
            }
            return result(friendship);
        }

        if (friendship.getState() != FriendshipState.PENDING) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "La solicitud ya no está pendiente.");
        }
        if (isRequester) {
            throw forbidden();
        }

        if (decision == FriendshipDecision.DECLINE) {
            friendship.decline(actingPerson);
            return result(friendshipRepository.saveAndFlush(friendship));
        }

        requireNoActiveBlock(
                participants.first().getId(),
                participants.second().getId());

        OffsetDateTime acceptedAt = now();
        friendship.accept(actingPerson, acceptedAt);
        friendship = friendshipRepository.saveAndFlush(friendship);

        eventPublisher.publishEvent(new FriendshipAcceptedEvent(
                friendship.getId(),
                friendship.getPersonOne().getId(),
                friendship.getPersonTwo().getId(),
                acceptedAt.toInstant()
        ));

        return result(friendship);
    }

    @Transactional
    public void end(
            String authenticatedEmail,
            UUID friendshipId
    ) {
        if (friendshipId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }

        Account requester = requireEligiblePerson(authenticatedEmail);
        FriendshipAcceptanceProjection summary = friendshipRepository
                .findAcceptanceById(friendshipId)
                .orElseThrow(FriendshipService::friendshipNotFound);

        Participants participants = lockEligibleParticipants(
                summary.getPersonOneId(), summary.getPersonTwoId());
        Account actingPerson = participants.findById(requester.getId());
        if (actingPerson == null) {
            throw forbidden();
        }

        Friendship friendship = friendshipRepository
                .findByIdForUpdate(friendshipId)
                .orElseThrow(FriendshipService::friendshipNotFound);
        requireSameParticipants(friendship, participants);

        if (friendship.getState() == FriendshipState.ENDED) {
            return;
        }
        if (friendship.getState() != FriendshipState.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Solo se puede retirar una amistad activa.");
        }

        friendship.end(actingPerson, now());
        friendshipRepository.saveAndFlush(friendship);
    }

    private Participants lockEligibleParticipants(
            UUID firstId,
            UUID secondId
    ) {
        if (firstId == null || secondId == null
                || firstId.equals(secondId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }

        UUID lowerId = firstId.compareTo(secondId) < 0
                ? firstId
                : secondId;
        UUID higherId = lowerId.equals(firstId) ? secondId : firstId;

        Account first = accountRepository.findByIdForUpdate(lowerId)
                .orElseThrow(FriendshipService::friendshipNotFound);
        Account second = accountRepository.findByIdForUpdate(higherId)
                .orElseThrow(FriendshipService::friendshipNotFound);

        if (!policy.isEligiblePerson(first)
                || !policy.isEligiblePerson(second)) {
            throw forbidden();
        }

        return new Participants(first, second);
    }

    private Account requireEligiblePerson(String email) {
        if (email == null || email.isBlank()) {
            throw forbidden();
        }
        return accountRepository.findByEmailNormalized(
                        EmailAddressNormalizer.normalize(email))
                .filter(policy::isEligiblePerson)
                .orElseThrow(FriendshipService::forbidden);
    }

    private void requireNoActiveBlock(UUID firstId, UUID secondId) {
        if (accountBlockRepository
                .existsByBlocker_IdAndBlocked_IdAndActiveTrue(firstId, secondId)
                || accountBlockRepository
                .existsByBlocker_IdAndBlocked_IdAndActiveTrue(secondId, firstId)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "No se puede crear ni aceptar una amistad mientras exista un bloqueo.");
        }
    }

    private void requireSameParticipants(
            Friendship friendship,
            Participants participants
    ) {
        if (!friendship.getPersonOne().getId()
                .equals(participants.first().getId())
                || !friendship.getPersonTwo().getId()
                .equals(participants.second().getId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "La solicitud de amistad cambió durante la operación.");
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private static FriendshipResult result(Friendship friendship) {
        return new FriendshipResult(
                friendship.getId(), friendship.getState());
    }

    private static ResponseStatusException forbidden() {
        return new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "No tienes autorización para realizar esta operación.");
    }

    private static ResponseStatusException friendshipNotFound() {
        return new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "La solicitud de amistad no está disponible.");
    }

    public enum FriendshipDecision {
        ACCEPT,
        DECLINE
    }

    public record FriendshipResult(
            UUID id,
            FriendshipState state
    ) {
    }

    public record IncomingFriendshipRequest(
            UUID id,
            String requesterDisplayName,
            OffsetDateTime createdAt
    ) {
    }

    private record Participants(Account first, Account second) {

        Account findById(UUID id) {
            if (first.getId().equals(id)) {
                return first;
            }
            if (second.getId().equals(id)) {
                return second;
            }
            return null;
        }

        Account byId(UUID id) {
            Account person = findById(id);
            if (person == null) {
                throw FriendshipService.forbidden();
            }
            return person;
        }
    }
}
