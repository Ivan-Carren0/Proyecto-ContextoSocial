package cl.entrenos.emergency.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.security.AuthRateLimitService;
import cl.entrenos.emergency.domain.EmergencyAlert;
import cl.entrenos.emergency.domain.EmergencyAlertDelivery;
import cl.entrenos.emergency.domain.EmergencyAlertStatus;
import cl.entrenos.emergency.persistence.EmergencyAlertDeliveryRepository;
import cl.entrenos.emergency.persistence.EmergencyAlertRepository;
import cl.entrenos.trust.domain.TrustPermissionCategory;
import cl.entrenos.trust.domain.TrustRelationship;
import cl.entrenos.trust.persistence.TrustRelationshipRepository;
import cl.entrenos.trust.service.TrustAccessPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class EmergencyAlertService {
    private final AccountRepository accountRepository;
    private final TrustRelationshipRepository relationshipRepository;
    private final EmergencyAlertRepository alertRepository;
    private final EmergencyAlertDeliveryRepository deliveryRepository;
    private final EmergencyAlertDeliveryTransactions deliveryTransactions;
    private final EmergencyAlertDeliveryDispatcher dispatcher;
    private final TrustAccessPolicy accessPolicy;
    private final AuthRateLimitService rateLimitService;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public EmergencyAlertService(AccountRepository accountRepository,
                                 TrustRelationshipRepository relationshipRepository,
                                 EmergencyAlertRepository alertRepository,
                                 EmergencyAlertDeliveryRepository deliveryRepository,
                                 EmergencyAlertDeliveryTransactions deliveryTransactions,
                                 EmergencyAlertDeliveryDispatcher dispatcher,
                                 TrustAccessPolicy accessPolicy,
                                 AuthRateLimitService rateLimitService,
                                 Clock clock,
                                 PlatformTransactionManager transactionManager) {
        this.accountRepository = accountRepository;
        this.relationshipRepository = relationshipRepository;
        this.alertRepository = alertRepository;
        this.deliveryRepository = deliveryRepository;
        this.deliveryTransactions = deliveryTransactions;
        this.dispatcher = dispatcher;
        this.accessPolicy = accessPolicy;
        this.rateLimitService = rateLimitService;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public ActivationResult activate(String email, UUID idempotencyKey) {
        Account person = requirePerson(email);
        if (idempotencyKey == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Se requiere Idempotency-Key.");
        }
        if (!rateLimitService.allowEmergencyAlertRequest(person.getId())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Espera antes de volver a activar una alerta de emergencia.");
        }
        ActivationData created = Objects.requireNonNull(transactions.execute(status -> {
            Account owner = accountRepository.findByIdForUpdate(person.getId())
                    .filter(accessPolicy::isEligiblePerson)
                    .orElseThrow(EmergencyAlertService::notFound);
            var existing = alertRepository.findByOwner_IdAndIdempotencyKey(owner.getId(), idempotencyKey.toString());
            if (existing.isPresent()) return new ActivationData(existing.get().getId(), false,
                    deliveryRepository.findAllByAlert_IdOrderByIdAsc(existing.get().getId()).size() > 0);

            OffsetDateTime now = nowUtc();
            List<TrustRelationship> recipients = relationshipRepository
                    .findAllByOwner_IdAndEmergencyPermission(owner.getId(), TrustPermissionCategory.EMERGENCY_ALERTS)
                    .stream()
                    .filter(relationship -> relationship.hasPermission(TrustPermissionCategory.EMERGENCY_ALERTS))
                    .filter(relationship -> accessPolicy.isEligiblePerson(relationship.getOwner())
                            && accessPolicy.isEligiblePerson(relationship.getTrustedPerson()))
                    .toList();

            BigDecimal latitude = null;
            BigDecimal longitude = null;
            if (!recipients.isEmpty() && owner.getPersonProfile() != null
                    && owner.getPersonProfile().isLocationEnabled()
                    && owner.getPersonProfile().getApproximateLatitude() != null
                    && owner.getPersonProfile().getApproximateLongitude() != null) {
                latitude = owner.getPersonProfile().getApproximateLatitude().setScale(4, java.math.RoundingMode.HALF_UP);
                longitude = owner.getPersonProfile().getApproximateLongitude().setScale(4, java.math.RoundingMode.HALF_UP);
            }

            EmergencyAlert alert = alertRepository.saveAndFlush(new EmergencyAlert(
                    owner, idempotencyKey.toString(), now, latitude, longitude, !recipients.isEmpty()));
            recipients.forEach(relationship -> deliveryRepository.save(new EmergencyAlertDelivery(
                    alert, relationship, relationship.getTrustedPerson(), now)));
            deliveryRepository.flush();
            return new ActivationData(alert.getId(), true, !recipients.isEmpty());
        }));

        if (created.created() && created.hasRecipients()) {
            dispatcher.dispatchInitialAttemptForAlert(created.alertId());
        }
        EmergencyAlertStatusView state = readStatus(person, created.alertId());
        return new ActivationResult(state, created.hasRecipients(), created.created());
    }

    public EmergencyAlertStatusView getStatus(String email, UUID alertId) {
        Account requester = requirePerson(email);
        return readStatus(requester, alertId);
    }

    public EmergencyAlertStatusView respond(String email, UUID alertId) {
        Account responder = requirePerson(email);
        if (!rateLimitService.allowEmergencyAlertResponse(responder.getId())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Espera antes de enviar otra respuesta de emergencia.");
        }
        EmergencyAlertStatusView result = Objects.requireNonNull(transactions.execute(status -> {
            EmergencyAlertDelivery reference = deliveryRepository
                    .findByAlert_IdAndRecipient_Id(alertId, responder.getId())
                    .orElseThrow(EmergencyAlertService::notFound);
            TrustRelationship relationship = relationshipRepository.findByIdForUpdate(reference.getRelationship().getId())
                    .orElseThrow(EmergencyAlertService::notFound);
            EmergencyAlert alert = alertRepository.findByIdForUpdate(alertId)
                    .orElseThrow(EmergencyAlertService::notFound);
            EmergencyAlertDelivery delivery = deliveryRepository.findByIdForUpdate(reference.getId())
                    .orElseThrow(EmergencyAlertService::notFound);
            requireRecipientPermission(responder, alert, delivery, relationship);

            if (alert.getState() == EmergencyAlertStatus.RESPONDED) {
                if (alert.getResponder() == null || !alert.getResponder().getId().equals(responder.getId())) {
                    throw notFound();
                }
                return statusView(alert, true);
            }
            if (!isResponseEligibleDelivery(delivery.getStatus())
                    || alert.getState() == EmergencyAlertStatus.CANCELLED) {
                throw notFound();
            }

            OffsetDateTime now = nowUtc();
            if (!alert.respond(responder, now)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "La alerta ya no está disponible para responder.");
            }
            alertRepository.saveAndFlush(alert);
            deliveryTransactions.cancelPendingForAlert(alertId);
            return statusView(alert, true);
        }));
        return result;
    }

    public EmergencyAlertStatusView cancel(String email, UUID alertId) {
        Account owner = requirePerson(email);
        return Objects.requireNonNull(transactions.execute(status -> {
            EmergencyAlert alert = alertRepository.findByIdForUpdate(alertId)
                    .orElseThrow(EmergencyAlertService::notFound);
            if (!alert.getOwner().getId().equals(owner.getId())) throw notFound();
            OffsetDateTime now = nowUtc();
            if (alert.getState() == EmergencyAlertStatus.RESPONDED) {
                return statusView(alert, false);
            }
            alert.cancel(now);
            alertRepository.saveAndFlush(alert);
            deliveryTransactions.cancelPendingForAlert(alertId);
            return statusView(alert, false);
        }));
    }

    /** Called after the relationship row has been locked and its permission changed in TrustService. */
    public void onEmergencyPermissionRevoked(UUID relationshipId) {
        deliveryTransactions.cancelUndispatchedForRelationship(relationshipId, nowUtc());
    }

    private EmergencyAlertStatusView readStatus(Account requester, UUID alertId) {
        return Objects.requireNonNull(transactions.execute(status -> {
            EmergencyAlert alert = alertRepository.findByIdForUpdate(alertId)
                    .orElseThrow(EmergencyAlertService::notFound);
            boolean owner = alert.getOwner().getId().equals(requester.getId());
            EmergencyAlertDelivery delivery = null;
            if (!owner) {
                delivery = deliveryRepository.findByAlert_IdAndRecipient_Id(alertId, requester.getId())
                        .orElseThrow(EmergencyAlertService::notFound);
                TrustRelationship relationship = relationshipRepository
                        .findByOwner_IdAndTrustedPerson_Id(alert.getOwner().getId(), requester.getId())
                        .orElseThrow(EmergencyAlertService::notFound);
                requireRecipientPermission(requester, alert, delivery, relationship);
            }
            if (!owner && delivery != null && !isResponseEligibleDelivery(delivery.getStatus())) {
                throw notFound();
            }
            alert.reconcileDeadline(nowUtc());
            alertRepository.saveAndFlush(alert);
            return statusView(alert, !owner);
        }));
    }

    private static boolean isResponseEligibleDelivery(
            cl.entrenos.emergency.domain.EmergencyAlertDeliveryStatus status) {
        return status == cl.entrenos.emergency.domain.EmergencyAlertDeliveryStatus.PENDING
                || status == cl.entrenos.emergency.domain.EmergencyAlertDeliveryStatus.SENDING
                || status == cl.entrenos.emergency.domain.EmergencyAlertDeliveryStatus.SENT;
    }

    private void requireRecipientPermission(Account requester, EmergencyAlert alert,
                                            EmergencyAlertDelivery delivery, TrustRelationship relationship) {
        boolean valid = delivery.getAlert().getId().equals(alert.getId())
                && delivery.getRecipient().getId().equals(requester.getId())
                && relationship.getId().equals(delivery.getRelationship().getId())
                && relationship.getOwner().getId().equals(alert.getOwner().getId())
                && relationship.getTrustedPerson().getId().equals(requester.getId())
                && relationship.hasPermission(TrustPermissionCategory.EMERGENCY_ALERTS)
                && accessPolicy.isEligiblePerson(relationship.getOwner())
                && accessPolicy.isEligiblePerson(requester);
        if (!valid) throw notFound();
    }

    private EmergencyAlertStatusView statusView(EmergencyAlert alert, boolean recipient) {
        OffsetDateTime now = nowUtc();
        long seconds = now.isBefore(alert.getEscalationReadyAt())
                ? Math.max(0, Duration.between(now, alert.getEscalationReadyAt()).toSeconds()) : 0;
        boolean callsAvailable = alert.getState() == EmergencyAlertStatus.NO_RESPONSE;
        List<CallAction> calls = callsAvailable ? List.of(
                new CallAction("131", "Ambulancia", "tel:131"),
                new CallAction("132", "Bomberos", "tel:132"),
                new CallAction("133", "Carabineros", "tel:133")) : List.of();
        ApproximateLocation location = recipient && alert.getApproximateLatitude() != null
                && alert.getApproximateLongitude() != null
                ? new ApproximateLocation(alert.getApproximateLatitude(), alert.getApproximateLongitude()) : null;
        return new EmergencyAlertStatusView(alert.getId(), alert.getState(), alert.getStartedAt(),
                alert.getEscalationReadyAt(), seconds, callsAvailable, calls,
                alert.getResponseAt(), location);
    }

    private Account requirePerson(String email) {
        return accountRepository.findByEmailNormalized(email)
                .filter(accessPolicy::isEligiblePerson)
                .orElseThrow(EmergencyAlertService::notFound);
    }

    private OffsetDateTime nowUtc() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "La alerta no está disponible.");
    }

    private record ActivationData(UUID alertId, boolean created, boolean hasRecipients) { }

    public record ActivationResult(EmergencyAlertStatusView alert, boolean hasTrustedRecipients, boolean created) { }
    public record CallAction(String number, String service, String href) { }
    public record ApproximateLocation(BigDecimal latitude, BigDecimal longitude) {
        @Override public String toString() { return "ApproximateLocation[redacted]"; }
    }
    public record EmergencyAlertStatusView(UUID id, EmergencyAlertStatus state,
                                           OffsetDateTime startedAt, OffsetDateTime escalationReadyAt,
                                           long secondsUntilEscalation, boolean callActionsAvailable,
                                           List<CallAction> callActions, OffsetDateTime responseAt,
                                           ApproximateLocation approximateLocation) {
        @Override public String toString() { return "EmergencyAlertStatusView[id=" + id + ", state=" + state + ", privateFields=redacted]"; }
    }
}
