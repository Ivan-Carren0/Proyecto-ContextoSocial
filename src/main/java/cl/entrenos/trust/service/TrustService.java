package cl.entrenos.trust.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.security.AuthRateLimitService;
import cl.entrenos.emergency.service.EmergencyAlertService;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.account.service.PersonProfileService;
import cl.entrenos.account.service.TokenHasher;
import cl.entrenos.account.service.VerificationTokenGenerator;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.trust.domain.*;
import cl.entrenos.trust.persistence.TrustInvitationRepository;
import cl.entrenos.trust.persistence.TrustRelationshipRepository;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class TrustService {

    private static final int MAX_ACTIVE_EMERGENCY_ALERT_RECIPIENTS = 10;

    private final AccountRepository accountRepository;
    private final TrustInvitationRepository invitationRepository;
    private final TrustRelationshipRepository relationshipRepository;
    private final cl.entrenos.trust.persistence.FriendshipRepository friendshipRepository;
    private final cl.entrenos.trust.persistence.AccountBlockRepository accountBlockRepository;
    private final ActivityRepository activityRepository;
    private final ActivityEnrollmentRepository enrollmentRepository;
    private final PersonProfileService profileService;
    private final TrustAccessPolicy policy;
    private final VerificationTokenGenerator tokenGenerator;
    private final TrustInvitationEmailSender emailSender;
    private final AuthRateLimitService rateLimitService;
    private final Validator validator;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final EmergencyAlertService emergencyAlertService;

    public TrustService(
            AccountRepository accountRepository,
            TrustInvitationRepository invitationRepository,
            TrustRelationshipRepository relationshipRepository,
            cl.entrenos.trust.persistence.FriendshipRepository friendshipRepository,
            cl.entrenos.trust.persistence.AccountBlockRepository accountBlockRepository,
            ActivityRepository activityRepository,
            ActivityEnrollmentRepository enrollmentRepository,
            PersonProfileService profileService,
            TrustAccessPolicy policy,
            VerificationTokenGenerator tokenGenerator,
            TrustInvitationEmailSender emailSender,
            AuthRateLimitService rateLimitService,
            Validator validator,
            Clock clock,
            PlatformTransactionManager transactionManager,
            EmergencyAlertService emergencyAlertService) {

        this.accountRepository = accountRepository;
        this.invitationRepository = invitationRepository;
        this.relationshipRepository = relationshipRepository;
        this.friendshipRepository = friendshipRepository;
        this.accountBlockRepository = accountBlockRepository;
        this.activityRepository = activityRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.profileService = profileService;
        this.policy = policy;
        this.tokenGenerator = tokenGenerator;
        this.emailSender = emailSender;
        this.rateLimitService = rateLimitService;
        this.validator = validator;
        this.clock = clock;
        this.emergencyAlertService = emergencyAlertService;

        this.transactions =
                new TransactionTemplate(transactionManager);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public InvitationResult createInvitation(
            String email, InvitationCommand command) {

        if (command == null
                || !validator.validate(command).isEmpty()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Completa correctamente los datos de invitación.");
        }

        Account requester = requirePerson(email);

        if (!policy.canInvite(requester, command.email())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "No se puede crear esta invitación.");
        }

        if (!rateLimitService.allowTrustInvitationRequest(
                requester.getId())) {

            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Espera antes de realizar otra invitación.");
        }

        PendingDelivery delivery = Objects.requireNonNull(
                transactions.execute(status ->
                        prepareInvitation(
                                requester.getId(), command)));

        boolean deliveryConfirmed = emailSender.send(
                delivery.recipient(),
                delivery.rawToken());

        return new InvitationResult(
                delivery.invitation(),
                deliveryConfirmed);
    }

    private PendingDelivery prepareInvitation(
            UUID ownerId, InvitationCommand command) {

        Account owner = lockPerson(ownerId);
        OffsetDateTime now = now();

        if (!policy.canInvite(owner, command.email())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST);
        }

        boolean alreadyTrusted = relationshipRepository
                .findAllByOwner_IdOrderByUpdatedAtDesc(ownerId)
                .stream()
                .anyMatch(relationship ->
                        relationship.getState()
                                == TrustRelationshipState.ACTIVE
                                && relationship.getTrustedPerson()
                                .getEmailNormalized()
                                .equals(command.email()));

        if (alreadyTrusted) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Ya existe un vínculo activo con esta persona.");
        }

        List<TrustInvitation> pending = invitationRepository
                .findAllByOwner_IdAndInvitedEmailAndState(
                        ownerId,
                        command.email(),
                        TrustInvitationState.PENDING);

        pending.forEach(invitation ->
                invitation.expireIfDue(now));

        String rawToken = tokenGenerator.generate();
        String hash = TokenHasher.sha256(rawToken);

        TrustInvitation invitation = pending.stream()
                .filter(candidate -> candidate.isPendingAt(now))
                .findFirst()
                .orElse(null);

        if (invitation != null) {

            invitation.reissueToken(
                    hash,
                    command.name(),
                    command.relationship(),
                    now);

        } else {

            invitation = new TrustInvitation(
                    owner,
                    command.email(),
                    command.name(),
                    command.relationship(),
                    hash,
                    now);
        }

        invitation = invitationRepository.saveAndFlush(invitation);

        return new PendingDelivery(
                toInvitationView(invitation, now),
                invitation.getInvitedEmail(),
                rawToken);
    }

    @Transactional(readOnly = true)
    public List<InvitationView> getOwnInvitations(String email) {

        Account owner = requirePerson(email);
        OffsetDateTime now = now();

        return invitationRepository
                .findAllByOwner_IdOrderByCreatedAtDesc(owner.getId())
                .stream()
                .map(invitation ->
                        toInvitationView(invitation, now))
                .toList();
    }

    @Transactional(readOnly = true)
    public ReceivedInvitationView getReceivedInvitation(
            String email, String rawToken) {

        Account requester = requirePerson(email);

        String hash = tokenHash(rawToken);

        TrustInvitation invitation = invitationRepository
                .findByTokenHash(hash)
                .orElseThrow(TrustService::invalidInvitation);

        requireInvitationAccess(
                requester, invitation, hash, now());

        return new ReceivedInvitationView(
                invitation.getId(),
                displayName(invitation.getOwner()),
                invitation.getInvitedName(),
                invitation.getRelationshipLabel(),
                invitation.getExpiresAt());
    }

    @Transactional
    public DecisionResult respond(
            String email,
            UUID invitationId,
            String rawToken,
            InvitationDecision decision) {

        if (decision == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST);
        }

        Account requester = requirePerson(email);

        String hash = tokenHash(rawToken);

        UUID ownerId = invitationRepository
                .findOwnerIdByInvitationId(invitationId)
                .orElseThrow(TrustService::invalidInvitation);

        lockPerson(ownerId);

        TrustInvitation invitation = invitationRepository
                .findByIdForUpdate(invitationId)
                .orElseThrow(TrustService::invalidInvitation);

        OffsetDateTime now = now();

        requireInvitationAccess(
                requester, invitation, hash, now);

        if (decision == InvitationDecision.DECLINE) {

            invitation.decline(requester, now);

            invitationRepository.saveAndFlush(invitation);

            return new DecisionResult(
                    TrustInvitationState.DECLINED, null);
        }

        invitation.accept(requester, now);

        invitationRepository.saveAndFlush(invitation);

        TrustRelationship relationship =
                relationshipRepository.findByAccountsForUpdate(
                                ownerId, requester.getId())
                        .orElse(null);

        if (relationship == null) {

            relationship = new TrustRelationship(
                    invitation, requester, now);

        } else {

            if (relationship.getState()
                    == TrustRelationshipState.ACTIVE) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "El vínculo ya está activo.");
            }

            relationship.activateAgain(invitation, now);
        }

        relationship = relationshipRepository
                .saveAndFlush(relationship);

        return new DecisionResult(
                TrustInvitationState.ACCEPTED,
                relationship.getId());
    }

    @Transactional(readOnly = true)
    public List<RelationshipView> getOwnRelationships(
            String email) {

        Account owner = requirePerson(email);

        return relationshipRepository
                .findAllByOwner_IdOrderByUpdatedAtDesc(owner.getId())
                .stream()
                .map(this::toRelationshipView)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RelationshipView> getIncomingRelationships(
            String email) {

        Account requester = requirePerson(email);

        return relationshipRepository
                .findAllByTrustedPerson_IdAndStateOrderByUpdatedAtDesc(
                        requester.getId(),
                        TrustRelationshipState.ACTIVE)
                .stream()
                .filter(relationship ->
                        policy.isEligiblePerson(
                                relationship.getOwner()))
                .map(this::toRelationshipView)
                .toList();
    }

    @Transactional(readOnly = true)
    public RelationshipView getPermissions(
            String email, UUID relationshipId) {

        Account requester = requirePerson(email);

        TrustRelationship relationship =
                relationshipRepository.findById(relationshipId)
                        .orElseThrow(TrustService::accessDenied);

        requireOwner(requester, relationship);

        return toRelationshipView(relationship);
    }

    @Transactional
    public RelationshipView updatePermissions(
            String email,
            UUID relationshipId,
            Set<TrustPermissionCategory> permissions) {

        if (permissions == null
                || permissions.stream().anyMatch(Objects::isNull)) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Los permisos indicados no son válidos.");
        }

        Account requester = requirePerson(email);
        Account owner = lockPerson(requester.getId());

        TrustRelationship relationship = relationshipRepository
                .findByIdForUpdate(relationshipId)
                .orElseThrow(TrustService::accessDenied);

        if (!policy.canManageRelationship(
                owner,
                relationship.getOwner(),
                relationship.getState())) {

            throw accessDenied();
        }

        Set<TrustPermissionCategory> previousPermissions = relationship.getPermissions();
        boolean grantingEmergencyAlerts = !previousPermissions.contains(
                TrustPermissionCategory.EMERGENCY_ALERTS)
                && permissions.contains(TrustPermissionCategory.EMERGENCY_ALERTS);
        if (grantingEmergencyAlerts
                && relationshipRepository.countByOwner_IdAndStateAndPermission(
                owner.getId(), TrustRelationshipState.ACTIVE,
                TrustPermissionCategory.EMERGENCY_ALERTS)
                >= MAX_ACTIVE_EMERGENCY_ALERT_RECIPIENTS) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Ya alcanzaste el máximo de 10 personas de confianza con permiso de alertas SOS.");
        }

        relationship.replacePermissions(permissions, now());

        TrustRelationship saved = relationshipRepository.saveAndFlush(relationship);
        if (previousPermissions.contains(TrustPermissionCategory.EMERGENCY_ALERTS)
                && !permissions.contains(TrustPermissionCategory.EMERGENCY_ALERTS)) {
            emergencyAlertService.onEmergencyPermissionRevoked(relationshipId);
        }
        return toRelationshipView(saved);
    }

    @Transactional
    public void revokeRelationship(
            String email, UUID relationshipId) {

        Account requester = requirePerson(email);
        Account owner = lockPerson(requester.getId());

        TrustRelationship relationship = relationshipRepository
                .findByIdForUpdate(relationshipId)
                .orElseThrow(TrustService::accessDenied);

        requireOwner(owner, relationship);

        boolean hadEmergencyPermission = relationship.hasPermission(
                TrustPermissionCategory.EMERGENCY_ALERTS);
        relationship.revoke(now());

        relationshipRepository.saveAndFlush(relationship);
        if (hadEmergencyPermission) {
            emergencyAlertService.onEmergencyPermissionRevoked(relationshipId);
        }
    }

    @Transactional(readOnly = true)
    public Object readTrustedView(
            String email,
            UUID ownerId,
            TrustPermissionCategory category) {

        Account requester = requirePerson(email);

        TrustRelationship relationship = relationshipRepository
                .findByOwner_IdAndTrustedPerson_Id(
                        ownerId, requester.getId())
                .orElseThrow(TrustService::accessDenied);

        if (!policy.canReadCategory(
                requester,
                relationship.getOwner(),
                relationship.getTrustedPerson(),
                relationship.getState(),
                relationship.getPermissions(),
                category)) {

            throw accessDenied();
        }

        return switch (category) {

            case ACTIVITIES_AND_ENROLLMENTS ->
                    readActivities(ownerId);

            case PUBLIC_PROFILES ->
                    profileService.getPublicProfile(ownerId);

            case FRIENDSHIPS -> readFriendships(ownerId);
            case BLOCKED_USERS -> readBlockedUsers(ownerId);
            case EMERGENCY_ALERTS -> throw accessDenied();
        };
    }

    private List<TrustedPersonSummary> readFriendships(UUID ownerId) {
        return java.util.stream.Stream.concat(
                        friendshipRepository.findActiveFriendsAsPersonOne(
                                ownerId, cl.entrenos.trust.domain.FriendshipState.ACTIVE).stream(),
                        friendshipRepository.findActiveFriendsAsPersonTwo(
                                ownerId, cl.entrenos.trust.domain.FriendshipState.ACTIVE).stream())
                .sorted(java.util.Comparator
                        .comparing(TrustedPersonSummary::displayName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(TrustedPersonSummary::accountId))
                .toList();
    }

    private List<TrustedPersonSummary> readBlockedUsers(UUID ownerId) {
        return accountBlockRepository.findActiveBlockedUsers(ownerId).stream()
                .sorted(java.util.Comparator
                        .comparing(TrustedPersonSummary::displayName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(TrustedPersonSummary::accountId))
                .toList();
    }

    private TrustedActivitiesView readActivities(UUID ownerId) {

        List<TrustedActivityView> createdActivities =
                activityRepository
                        .findByCreator_IdOrderByStartsAtAsc(ownerId)
                        .stream()
                        .map(this::toActivityView)
                        .toList();

        List<TrustedEnrollmentView> enrollments =
                enrollmentRepository.findAllForPerson(ownerId)
                        .stream()
                        .map(enrollment -> new TrustedEnrollmentView(
                                enrollment.getStatus(),
                                toActivityView(
                                        enrollment.getActivity())))
                        .toList();

        return new TrustedActivitiesView(
                createdActivities, enrollments);
    }

    private TrustedActivityView toActivityView(Activity activity) {

        return new TrustedActivityView(
                activity.getId(),
                activity.getTitle(),
                activity.getCategory(),
                activity.getStartsAt(),
                activity.getDurationMinutes(),
                activity.getStatus());
    }

    private void requireInvitationAccess(
            Account requester,
            TrustInvitation invitation,
            String hash,
            OffsetDateTime now) {

        if (!policy.canRespondToInvitation(
                invitation.getOwner(),
                requester,
                invitation.getInvitedEmail(),
                invitation.getState(),
                invitation.getCreatedAt(),
                now,
                invitation.matchesTokenHash(hash))) {

            throw invalidInvitation();
        }
    }

    private void requireOwner(
            Account requester,
            TrustRelationship relationship) {

        if (!requester.getId().equals(
                relationship.getOwner().getId())) {

            throw accessDenied();
        }
    }

    private Account requirePerson(String email) {

        return accountRepository
                .findByEmailNormalized(
                        EmailAddressNormalizer.normalize(email))
                .filter(policy::isEligiblePerson)
                .orElseThrow(TrustService::accessDenied);
    }

    private Account lockPerson(UUID accountId) {

        return accountRepository.findByIdForUpdate(accountId)
                .filter(policy::isEligiblePerson)
                .orElseThrow(TrustService::accessDenied);
    }

    private String tokenHash(String rawToken) {

        if (rawToken == null
                || !rawToken.matches("[A-Za-z0-9_-]{43}")) {

            throw invalidInvitation();
        }

        return TokenHasher.sha256(rawToken);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private String displayName(Account account) {

        return account.getPersonProfile() == null
                ? "Persona de EntreNos"
                : account.getPersonProfile().getDisplayName();
    }

    private InvitationView toInvitationView(
            TrustInvitation invitation,
            OffsetDateTime now) {

        return new InvitationView(
                invitation.getId(),
                invitation.getInvitedName(),
                invitation.getInvitedEmail(),
                invitation.getRelationshipLabel(),
                invitation.effectiveStateAt(now),
                invitation.getExpiresAt());
    }

    private RelationshipView toRelationshipView(
            TrustRelationship relationship) {

        return new RelationshipView(
                relationship.getId(),
                relationship.getOwner().getId(),
                displayName(relationship.getOwner()),
                relationship.getTrustedPerson().getId(),
                displayName(relationship.getTrustedPerson()),
                relationship.getInvitation().getRelationshipLabel(),
                relationship.getState(),
                relationship.getPermissions());
    }

    private static AccessDeniedException accessDenied() {
        return new AccessDeniedException(
                "No tienes autorización para realizar esta operación.");
    }

    private static ResponseStatusException invalidInvitation() {

        return new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "La invitación no está disponible.");
    }

    public enum InvitationDecision {
        ACCEPT,
        DECLINE
    }

    public record InvitationCommand(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 100) String relationship) {

        public InvitationCommand {
            email = EmailAddressNormalizer.normalize(email);
        }
    }

    public record InvitationView(
            UUID id,
            String name,
            String email,
            String relationship,
            TrustInvitationState state,
            OffsetDateTime expiresAt) {
    }

    public record InvitationResult(
            InvitationView invitation,
            boolean deliveryConfirmed) {
    }

    public record ReceivedInvitationView(
            UUID id,
            String ownerName,
            String invitedName,
            String relationship,
            OffsetDateTime expiresAt) {
    }

    public record DecisionResult(
            TrustInvitationState state,
            UUID relationshipId) {
    }

    public record RelationshipView(
            UUID id,
            UUID ownerId,
            String ownerName,
            UUID trustedPersonId,
            String trustedPersonName,
            String relationship,
            TrustRelationshipState state,
            Set<TrustPermissionCategory> permissions) {
    }

    public record TrustedActivityView(
            UUID id,
            String title,
            String category,
            OffsetDateTime startsAt,
            int durationMinutes,
            ActivityStatus status) {
    }

    public record TrustedEnrollmentView(
            ActivityEnrollmentStatus status,
            TrustedActivityView activity) {
    }

    public record TrustedActivitiesView(
            List<TrustedActivityView> createdActivities,
            List<TrustedEnrollmentView> enrollments) {
    }

    private record PendingDelivery(
            InvitationView invitation,
            String recipient,
            String rawToken) {

        @Override
        public String toString() {
            return "PendingDelivery[redacted]";
        }
    }
}
